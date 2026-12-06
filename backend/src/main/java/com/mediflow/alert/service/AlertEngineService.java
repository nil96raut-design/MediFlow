package com.mediflow.alert.service;

import com.mediflow.alert.domain.Alert;
import com.mediflow.alert.domain.AlertSeverity;
import com.mediflow.alert.domain.AlertStatus;
import com.mediflow.alert.domain.AlertType;
import com.mediflow.alert.dto.AlertDtos;
import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.config.AppProperties;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AlertEngineService {

    private static final List<AlertStatus> ACTIVE_STATUSES = List.of(AlertStatus.OPEN, AlertStatus.ACKNOWLEDGED);

    private final AlertRepository alertRepository;
    private final HospitalRepository hospitalRepository;
    private final MedicineRepository medicineRepository;
    private final InventoryBatchRepository batchRepository;
    private final DailyConsumptionRepository consumptionRepository;
    private final HospitalAccessGuard accessGuard;
    private final AppProperties appProperties;
    private final Clock clock;

    public AlertEngineService(
            AlertRepository alertRepository,
            HospitalRepository hospitalRepository,
            MedicineRepository medicineRepository,
            InventoryBatchRepository batchRepository,
            DailyConsumptionRepository consumptionRepository,
            HospitalAccessGuard accessGuard,
            AppProperties appProperties,
            Clock clock
    ) {
        this.alertRepository = alertRepository;
        this.hospitalRepository = hospitalRepository;
        this.medicineRepository = medicineRepository;
        this.batchRepository = batchRepository;
        this.consumptionRepository = consumptionRepository;
        this.accessGuard = accessGuard;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    @Transactional
    public AlertDtos.AlertEvaluationSummary evaluateAllAlerts() {
        LocalDate today = LocalDate.now(clock);
        Instant now = clock.instant();
        ThresholdConfig cfg = thresholds();

        Map<Long, Hospital> hospitals = hospitalRepository.findAll().stream()
                .filter(Hospital::isActive)
                .collect(Collectors.toMap(Hospital::getId, Function.identity()));
        Map<Long, Medicine> medicines = medicineRepository.findAll().stream()
                .collect(Collectors.toMap(Medicine::getId, Function.identity()));

        List<InventoryBatch> allBatches = batchRepository.findAll();
        LocalDate windowStart = today.minusDays(Math.max(1, cfg.estimationWindowDays) - 1L);
        List<DailyConsumption> windowConsumptions = consumptionRepository.searchConsumptions(
                null, null, windowStart, today
        );

        Map<String, Alert> activeByDedupKey = new HashMap<>();
        for (Alert existing : alertRepository.findByStatusIn(ACTIVE_STATUSES)) {
            activeByDedupKey.putIfAbsent(existing.getDedupKey(), existing);
        }

        Set<String> triggeredKeys = new HashSet<>();
        int[] counters = new int[2]; // [0]=created, [1]=updated

        // 1. Batch-level expiry checks (actual inventory records)
        for (InventoryBatch batch : allBatches) {
            Hospital hospital = hospitals.get(batch.getHospitalId());
            Medicine medicine = medicines.get(batch.getMedicineId());
            if (hospital == null || medicine == null || batch.getQuantityOnHand() <= 0) {
                continue;
            }

            long daysRemaining = ChronoUnit.DAYS.between(today, batch.getExpiryDate());
            String medLabel = formatMedicine(medicine);

            if (daysRemaining <= 0) {
                String dedupKey = "EXPIRED_BATCH:H" + hospital.getId() + ":B" + batch.getId();
                triggeredKeys.add(dedupKey);
                upsertAlert(
                        activeByDedupKey, counters, dedupKey,
                        hospital.getId(), medicine.getId(), batch.getId(),
                        AlertType.EXPIRED_BATCH, AlertSeverity.CRITICAL, false,
                        "Expired Batch Blocked — " + batch.getBatchNumber(),
                        String.format("%s batch %s at %s expired on %s (%d units remaining). Write-off required.",
                                medLabel, batch.getBatchNumber(), hospital.getName(), batch.getExpiryDate(), batch.getQuantityOnHand()),
                        now
                );
            } else if (batch.getStatus() == BatchStatus.ACTIVE && daysRemaining <= cfg.expiringSoonDays) {
                String dedupKey = "EXPIRING_SOON:H" + hospital.getId() + ":B" + batch.getId();
                triggeredKeys.add(dedupKey);
                AlertSeverity sev = daysRemaining <= 15 ? AlertSeverity.HIGH : AlertSeverity.MEDIUM;
                upsertAlert(
                        activeByDedupKey, counters, dedupKey,
                        hospital.getId(), medicine.getId(), batch.getId(),
                        AlertType.EXPIRING_SOON, sev, false,
                        String.format("Batch Expiring in %d Days — %s", daysRemaining, batch.getBatchNumber()),
                        String.format("%s batch %s (%d %s) at %s expires on %s (threshold: %dd).",
                                medLabel, batch.getBatchNumber(), batch.getQuantityOnHand(), medicine.getUnitOfMeasure(),
                                hospital.getName(), batch.getExpiryDate(), cfg.expiringSoonDays),
                        now
                );
            }
        }

        // 2. Hospital-medicine stock & consumption-estimate checks
        Map<String, List<InventoryBatch>> batchesByPair = allBatches.stream()
                .collect(Collectors.groupingBy(b -> pairKey(b.getHospitalId(), b.getMedicineId())));

        Map<String, Integer> consumedByPair = new HashMap<>();
        for (DailyConsumption dc : windowConsumptions) {
            consumedByPair.merge(pairKey(dc.getHospitalId(), dc.getMedicineId()), dc.getQuantityConsumed(), Integer::sum);
        }

        Set<String> allPairs = new HashSet<>(batchesByPair.keySet());
        allPairs.addAll(consumedByPair.keySet());

        for (String pair : allPairs) {
            String[] parts = pair.split(":");
            Long hospitalId = Long.valueOf(parts[0]);
            Long medicineId = Long.valueOf(parts[1]);
            Hospital hospital = hospitals.get(hospitalId);
            Medicine medicine = medicines.get(medicineId);
            if (hospital == null || medicine == null || !medicine.isActive()) {
                continue;
            }

            List<InventoryBatch> pairBatches = batchesByPair.getOrDefault(pair, List.of());
            int usableStock = pairBatches.stream()
                    .filter(b -> b.getStatus() == BatchStatus.ACTIVE && b.getExpiryDate().isAfter(today))
                    .mapToInt(InventoryBatch::getQuantityOnHand)
                    .sum();

            int safetyStock = medicine.getDefaultSafetyStockQty();
            int criticalFloor = (int) Math.floor(safetyStock * cfg.criticalStockRatio);
            int lowCeiling = (int) Math.ceil(safetyStock * cfg.lowStockMultiplier);

            int consumedWindowTotal = consumedByPair.getOrDefault(pair, 0);
            double avgDailyDemand = consumedWindowTotal / (double) cfg.estimationWindowDays;
            Double daysOfCover = avgDailyDemand > 0.0 ? (usableStock / avgDailyDemand) : null;

            String medLabel = formatMedicine(medicine);

            boolean criticalByStock = usableStock == 0 || (safetyStock > 0 && usableStock <= criticalFloor);
            boolean criticalByCover = daysOfCover != null && daysOfCover < cfg.criticalDaysOfCover;

            if (criticalByStock || criticalByCover) {
                String dedupKey = "CRITICAL_INVENTORY:H" + hospitalId + ":M" + medicineId;
                triggeredKeys.add(dedupKey);
                boolean estimateDriven = !criticalByStock;
                String msg = criticalByStock
                        ? String.format("Actual usable stock for %s at %s is %d %s (critical threshold <= %d; safety stock %d).",
                        medLabel, hospital.getName(), usableStock, medicine.getUnitOfMeasure(), criticalFloor, safetyStock)
                        : String.format("Estimated %.1f days of cover for %s at %s based on %.1f/day %d-day usage (usable: %d).",
                        daysOfCover, medLabel, hospital.getName(), avgDailyDemand, cfg.estimationWindowDays, usableStock);
                upsertAlert(
                        activeByDedupKey, counters, dedupKey,
                        hospitalId, medicineId, null,
                        AlertType.CRITICAL_INVENTORY, AlertSeverity.CRITICAL, estimateDriven,
                        "Critical Inventory — " + medicine.getGenericName(),
                        msg,
                        now
                );
            } else if (usableStock < lowCeiling) {
                String dedupKey = "LOW_STOCK:H" + hospitalId + ":M" + medicineId;
                triggeredKeys.add(dedupKey);
                upsertAlert(
                        activeByDedupKey, counters, dedupKey,
                        hospitalId, medicineId, null,
                        AlertType.LOW_STOCK, AlertSeverity.HIGH, false,
                        "Low Stock Below Safety Threshold — " + medicine.getGenericName(),
                        String.format("Actual usable stock for %s at %s is %d %s (safety stock threshold: %d).",
                                medLabel, hospital.getName(), usableStock, medicine.getUnitOfMeasure(), lowCeiling),
                        now
                );
            }

            if (daysOfCover != null && daysOfCover <= cfg.stockoutRiskDays) {
                String dedupKey = "STOCKOUT_RISK:H" + hospitalId + ":M" + medicineId;
                triggeredKeys.add(dedupKey);
                AlertSeverity sev = daysOfCover < cfg.criticalDaysOfCover ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
                upsertAlert(
                        activeByDedupKey, counters, dedupKey,
                        hospitalId, medicineId, null,
                        AlertType.STOCKOUT_RISK, sev, true,
                        String.format("Estimated Stockout Risk (%.1fd Cover) — %s", daysOfCover, medicine.getGenericName()),
                        String.format("Calculated estimate: %.1f units/day avg over %dd leaves ~%.1f days of cover at %s (usable: %d).",
                                avgDailyDemand, cfg.estimationWindowDays, daysOfCover, hospital.getName(), usableStock),
                        now
                );
            }
        }

        // 3. Auto-resolve active alerts whose condition has cleared
        int resolvedCount = 0;
        for (Map.Entry<String, Alert> entry : activeByDedupKey.entrySet()) {
            if (!triggeredKeys.contains(entry.getKey())) {
                Alert stale = entry.getValue();
                stale.setStatus(AlertStatus.RESOLVED);
                stale.setResolvedAt(now);
                alertRepository.save(stale);
                resolvedCount++;
            }
        }

        int openCount = (int) alertRepository.countByStatus(AlertStatus.OPEN);
        return new AlertDtos.AlertEvaluationSummary(counters[0], counters[1], resolvedCount, openCount);
    }

    @Transactional(readOnly = true)
    public List<AlertDtos.AlertResponse> listAlerts(
            Long requestedHospitalId,
            AlertStatus status,
            AlertSeverity severity,
            AlertType alertType
    ) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(requestedHospitalId);
        List<Alert> alerts = alertRepository.searchAlerts(scopedHospitalId, status, severity, alertType);
        if (alerts.isEmpty()) {
            return List.of();
        }

        Map<Long, Hospital> hospitals = hospitalRepository.findAllById(
                alerts.stream().map(Alert::getHospitalId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(Hospital::getId, Function.identity()));

        Set<Long> medIds = alerts.stream().map(Alert::getMedicineId).filter(id -> id != null).collect(Collectors.toSet());
        Map<Long, Medicine> medicines = medIds.isEmpty() ? Map.of() :
                medicineRepository.findAllById(medIds).stream().collect(Collectors.toMap(Medicine::getId, Function.identity()));

        Set<Long> batchIds = alerts.stream().map(Alert::getBatchId).filter(id -> id != null).collect(Collectors.toSet());
        Map<Long, InventoryBatch> batches = batchIds.isEmpty() ? Map.of() :
                batchRepository.findAllById(batchIds).stream().collect(Collectors.toMap(InventoryBatch::getId, Function.identity()));

        return alerts.stream()
                .map(a -> toDto(
                        a,
                        hospitals.get(a.getHospitalId()),
                        a.getMedicineId() != null ? medicines.get(a.getMedicineId()) : null,
                        a.getBatchId() != null ? batches.get(a.getBatchId()) : null
                ))
                .toList();
    }

    @Transactional
    public AlertDtos.AlertResponse acknowledgeAlert(Long alertId) {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        Alert alert = alertRepository.findById(alertId)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Alert not found: " + alertId));
        accessGuard.assertHospitalAccess(alert.getHospitalId());

        if (alert.getStatus() == AlertStatus.RESOLVED) {
            throw new DomainException(ErrorCode.INVALID_STATE_TRANSITION, "Resolved alert cannot be acknowledged.");
        }
        if (alert.getStatus() == AlertStatus.OPEN) {
            alert.setStatus(AlertStatus.ACKNOWLEDGED);
            alert.setAcknowledgedBy(principal.userId());
            alert.setAcknowledgedAt(clock.instant());
            alert = alertRepository.save(alert);
        }

        Hospital h = hospitalRepository.findById(alert.getHospitalId()).orElse(null);
        Medicine m = alert.getMedicineId() != null ? medicineRepository.findById(alert.getMedicineId()).orElse(null) : null;
        InventoryBatch b = alert.getBatchId() != null ? batchRepository.findById(alert.getBatchId()).orElse(null) : null;
        return toDto(alert, h, m, b);
    }

    private void upsertAlert(
            Map<String, Alert> activeByDedupKey,
            int[] counters,
            String dedupKey,
            Long hospitalId,
            Long medicineId,
            Long batchId,
            AlertType type,
            AlertSeverity severity,
            boolean calculatedEstimate,
            String title,
            String message,
            Instant now
    ) {
        Alert existing = activeByDedupKey.get(dedupKey);
        if (existing != null) {
            existing.setSeverity(severity);
            existing.setTitle(title);
            existing.setMessage(message);
            existing.setCalculatedEstimate(calculatedEstimate);
            alertRepository.save(existing);
            counters[1]++;
            return;
        }

        Alert fresh = new Alert();
        fresh.setHospitalId(hospitalId);
        fresh.setMedicineId(medicineId);
        fresh.setBatchId(batchId);
        fresh.setAlertType(type);
        fresh.setSeverity(severity);
        fresh.setStatus(AlertStatus.OPEN);
        fresh.setTitle(title);
        fresh.setMessage(message);
        fresh.setCalculatedEstimate(calculatedEstimate);
        fresh.setDedupKey(dedupKey);
        fresh.setCreatedAt(now);
        Alert saved = alertRepository.save(fresh);
        activeByDedupKey.put(dedupKey, saved);
        counters[0]++;
    }

    private ThresholdConfig thresholds() {
        AppProperties.Alerts cfg = appProperties.alerts();
        if (cfg == null) {
            return new ThresholdConfig(45, 5, 2.0, 0.25, 1.0, 14);
        }
        return new ThresholdConfig(
                cfg.expiringSoonDays() > 0 ? cfg.expiringSoonDays() : 45,
                cfg.stockoutRiskDays() > 0 ? cfg.stockoutRiskDays() : 5,
                cfg.criticalDaysOfCover() > 0 ? cfg.criticalDaysOfCover() : 2.0,
                cfg.criticalStockRatio() > 0 ? cfg.criticalStockRatio() : 0.25,
                cfg.lowStockMultiplier() > 0 ? cfg.lowStockMultiplier() : 1.0,
                cfg.estimationWindowDays() > 0 ? cfg.estimationWindowDays() : 14
        );
    }

    private record ThresholdConfig(
            int expiringSoonDays,
            int stockoutRiskDays,
            double criticalDaysOfCover,
            double criticalStockRatio,
            double lowStockMultiplier,
            int estimationWindowDays
    ) {}

    private String pairKey(Long hospitalId, Long medicineId) {
        return hospitalId + ":" + medicineId;
    }

    private String formatMedicine(Medicine m) {
        return m.getGenericName() + " " + m.getStrength() + " (" + m.getDosageForm() + ")";
    }

    private AlertDtos.AlertResponse toDto(Alert a, Hospital h, Medicine m, InventoryBatch b) {
        return new AlertDtos.AlertResponse(
                a.getId(),
                a.getHospitalId(),
                h != null ? h.getName() : "Hospital #" + a.getHospitalId(),
                a.getMedicineId(),
                m != null ? m.getMedicineCode() : null,
                m != null ? formatMedicine(m) : null,
                a.getBatchId(),
                b != null ? b.getBatchNumber() : null,
                a.getAlertType(),
                a.getSeverity(),
                a.getStatus(),
                a.getTitle(),
                a.getMessage(),
                a.isCalculatedEstimate(),
                a.getCreatedAt(),
                a.getUpdatedAt(),
                a.getAcknowledgedAt(),
                a.getResolvedAt()
        );
    }
}
