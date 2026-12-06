package com.mediflow.analytics.service;

import com.mediflow.alert.domain.Alert;
import com.mediflow.alert.domain.AlertStatus;
import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.analytics.dto.DashboardDtos;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.config.AppProperties;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.transfer.domain.Transfer;
import com.mediflow.transfer.domain.TransferBatchAllocation;
import com.mediflow.transfer.domain.TransferStatus;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class DashboardAnalyticsService {

    private static final DateTimeFormatter LABEL_FMT = DateTimeFormatter.ofPattern("MMM dd");

    private final HospitalRepository hospitalRepository;
    private final MedicineRepository medicineRepository;
    private final InventoryBatchRepository batchRepository;
    private final DailyConsumptionRepository consumptionRepository;
    private final AlertRepository alertRepository;
    private final TransferRepository transferRepository;
    private final TransferBatchAllocationRepository allocationRepository;
    private final StockMovementRepository movementRepository;
    private final HospitalAccessGuard accessGuard;
    private final AppProperties appProperties;
    private final Clock clock;

    public DashboardAnalyticsService(
            HospitalRepository hospitalRepository,
            MedicineRepository medicineRepository,
            InventoryBatchRepository batchRepository,
            DailyConsumptionRepository consumptionRepository,
            AlertRepository alertRepository,
            TransferRepository transferRepository,
            TransferBatchAllocationRepository allocationRepository,
            StockMovementRepository movementRepository,
            HospitalAccessGuard accessGuard,
            AppProperties appProperties,
            Clock clock
    ) {
        this.hospitalRepository = hospitalRepository;
        this.medicineRepository = medicineRepository;
        this.batchRepository = batchRepository;
        this.consumptionRepository = consumptionRepository;
        this.alertRepository = alertRepository;
        this.transferRepository = transferRepository;
        this.allocationRepository = allocationRepository;
        this.movementRepository = movementRepository;
        this.accessGuard = accessGuard;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public DashboardDtos.DashboardAnalyticsResponse getDashboardAnalytics(
            Long requestedHospitalId,
            Integer requestedDays,
            String categoryFilter
    ) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(requestedHospitalId);
        LocalDate today = LocalDate.now(clock);

        int windowDays = requestedDays == null ? defaultEstimationWindow() : Math.max(7, Math.min(30, requestedDays));
        int expiringDays = defaultExpiringDays();
        int riskDays = defaultStockoutRiskDays();
        double criticalRatio = defaultCriticalRatio();

        String normalizedCategory = (categoryFilter != null && !categoryFilter.isBlank()
                && !"ALL".equalsIgnoreCase(categoryFilter.trim()))
                ? categoryFilter.trim()
                : null;

        List<Hospital> scopedHospitals = hospitalRepository.findAll().stream()
                .filter(Hospital::isActive)
                .filter(h -> scopedHospitalId == null || h.getId().equals(scopedHospitalId))
                .toList();

        List<Medicine> allActiveMedicines = medicineRepository.findAll().stream()
                .filter(Medicine::isActive)
                .toList();
        List<String> categories = allActiveMedicines.stream()
                .map(Medicine::getCategory)
                .distinct()
                .sorted()
                .toList();

        Map<Long, Medicine> filteredMedicines = allActiveMedicines.stream()
                .filter(m -> normalizedCategory == null || m.getCategory().equalsIgnoreCase(normalizedCategory))
                .collect(Collectors.toMap(Medicine::getId, Function.identity()));

        List<InventoryBatch> batches = batchRepository.searchBatches(scopedHospitalId, null, null, today, null).stream()
                .filter(b -> filteredMedicines.containsKey(b.getMedicineId()))
                .toList();

        LocalDate windowStart = today.minusDays(windowDays - 1L);
        List<DailyConsumption> consumptions = consumptionRepository.searchConsumptions(
                scopedHospitalId, null, windowStart, today
        ).stream()
                .filter(c -> filteredMedicines.containsKey(c.getMedicineId()))
                .toList();

        List<Alert> openAlertsList = alertRepository.searchAlerts(scopedHospitalId, AlertStatus.OPEN, null, null).stream()
                .filter(a -> a.getMedicineId() == null || filteredMedicines.containsKey(a.getMedicineId()))
                .toList();

        LocalDate expiringCutoff = today.plusDays(expiringDays);
        long totalAvailableStock = 0;
        long expiringBatches = 0;
        long expiredBatches = 0;

        Map<Long, long[]> hospitalStockAgg = new HashMap<>(); // [usable, expiringSoon, expired]
        Map<String, Integer> usableByPair = new HashMap<>();

        for (InventoryBatch b : batches) {
            long[] agg = hospitalStockAgg.computeIfAbsent(b.getHospitalId(), k -> new long[3]);
            boolean dateExpired = !b.getExpiryDate().isAfter(today);
            if (b.getStatus() == BatchStatus.EXPIRED || dateExpired) {
                if (b.getQuantityOnHand() > 0) {
                    expiredBatches++;
                    agg[2] += b.getQuantityOnHand();
                }
            } else if (b.getStatus() == BatchStatus.ACTIVE && b.getQuantityOnHand() > 0) {
                totalAvailableStock += b.getQuantityOnHand();
                agg[0] += b.getQuantityOnHand();
                usableByPair.merge(b.getHospitalId() + ":" + b.getMedicineId(), b.getQuantityOnHand(), Integer::sum);

                if (!b.getExpiryDate().isAfter(expiringCutoff)) {
                    expiringBatches++;
                    agg[1] += b.getQuantityOnHand();
                }
            }
        }

        // Consumption aggregations
        Map<LocalDate, Integer> dailyActuals = new HashMap<>();
        Map<String, Integer> consumedByPair = new HashMap<>();
        int totalConsumedWindow = 0;
        for (DailyConsumption dc : consumptions) {
            dailyActuals.merge(dc.getConsumptionDate(), dc.getQuantityConsumed(), Integer::sum);
            consumedByPair.merge(dc.getHospitalId() + ":" + dc.getMedicineId(), dc.getQuantityConsumed(), Integer::sum);
            totalConsumedWindow += dc.getQuantityConsumed();
        }

        // Pair posture counts (actual stock vs safety threshold, plus calculated stockout risk)
        Set<String> allPairs = new HashSet<>();
        for (InventoryBatch b : batches) {
            allPairs.add(b.getHospitalId() + ":" + b.getMedicineId());
        }
        allPairs.addAll(consumedByPair.keySet());

        long lowStockMedicines = 0;
        long healthySkus = 0;
        long lowSkus = 0;
        long criticalSkus = 0;
        long stockoutRiskCount = 0;

        for (String pair : allPairs) {
            Long medId = Long.valueOf(pair.split(":")[1]);
            Medicine med = filteredMedicines.get(medId);
            if (med == null) continue;

            int usable = usableByPair.getOrDefault(pair, 0);
            int safety = med.getDefaultSafetyStockQty();
            int criticalFloor = (int) Math.floor(safety * criticalRatio);

            if (usable == 0 || (safety > 0 && usable <= criticalFloor)) {
                criticalSkus++;
                lowStockMedicines++;
            } else if (usable < safety) {
                lowSkus++;
                lowStockMedicines++;
            } else {
                healthySkus++;
            }

            int pairConsumed = consumedByPair.getOrDefault(pair, 0);
            if (pairConsumed > 0) {
                double pairDailyRate = pairConsumed / (double) windowDays;
                double pairCover = usable / pairDailyRate;
                if (pairCover <= riskDays) {
                    stockoutRiskCount++;
                }
            }
        }

        double estimatedDailyBurnRate = round2(totalConsumedWindow / (double) windowDays);
        Double estimatedDaysOfCover = estimatedDailyBurnRate > 0.0
                ? round2(totalAvailableStock / estimatedDailyBurnRate)
                : null;

        List<DashboardDtos.ConsumptionTrendPoint> trend = new ArrayList<>();
        for (int i = 0; i < windowDays; i++) {
            LocalDate d = windowStart.plusDays(i);
            int actual = dailyActuals.getOrDefault(d, 0);
            trend.add(new DashboardDtos.ConsumptionTrendPoint(
                    d,
                    d.format(LABEL_FMT),
                    actual,
                    estimatedDailyBurnRate
            ));
        }

        List<DashboardDtos.StockHealthBucket> healthBuckets = List.of(
                new DashboardDtos.StockHealthBucket("Healthy SKUs", healthySkus, "HEALTHY"),
                new DashboardDtos.StockHealthBucket("Low Stock SKUs", lowSkus, "LOW"),
                new DashboardDtos.StockHealthBucket("Critical SKUs", criticalSkus, "CRITICAL"),
                new DashboardDtos.StockHealthBucket("Expiring Batches", expiringBatches, "EXPIRING")
        );

        Map<Long, Long> openAlertsByHosp = openAlertsList.stream()
                .collect(Collectors.groupingBy(Alert::getHospitalId, Collectors.counting()));

        List<DashboardDtos.HospitalStockPoint> hospitalSeries = scopedHospitals.stream()
                .map(h -> {
                    long[] agg = hospitalStockAgg.getOrDefault(h.getId(), new long[3]);
                    return new DashboardDtos.HospitalStockPoint(
                            h.getId(),
                            h.getName(),
                            agg[0],
                            agg[1],
                            agg[2],
                            openAlertsByHosp.getOrDefault(h.getId(), 0L)
                    );
                })
                .toList();

        long pendingTransfers = transferRepository.countPendingTransfers(scopedHospitalId);

        var actualMetrics = new DashboardDtos.ActualOverviewMetrics(
                scopedHospitals.size(),
                filteredMedicines.size(),
                totalAvailableStock,
                lowStockMedicines,
                expiringBatches,
                expiredBatches,
                openAlertsList.size(),
                pendingTransfers,
                true,
                expiringDays
        );

        var calculatedEstimates = new DashboardDtos.CalculatedEstimates(
                windowDays,
                riskDays,
                estimatedDailyBurnRate,
                estimatedDaysOfCover,
                stockoutRiskCount,
                String.format("Calculated estimate using %d-day zero-filled daily mean from actual daily_consumptions.", windowDays)
        );

        return new DashboardDtos.DashboardAnalyticsResponse(
                actualMetrics,
                calculatedEstimates,
                trend,
                healthBuckets,
                hospitalSeries,
                categories
        );
    }

    @Transactional(readOnly = true)
    public DashboardDtos.ReportsAnalyticsResponse getReportsAnalytics(Long requestedHospitalId) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(requestedHospitalId);
        int expiringDays = defaultExpiringDays();

        List<Hospital> hospitals = hospitalRepository.findAll().stream()
                .filter(Hospital::isActive)
                .filter(h -> scopedHospitalId == null || h.getId().equals(scopedHospitalId))
                .toList();

        List<Transfer> transfers = transferRepository.searchTransfers(scopedHospitalId, null, null);
        long totalTransfers = transfers.size();
        long completedTransfers = transfers.stream()
                .filter(t -> t.getStatus() == TransferStatus.RECEIVED)
                .count();
        long inTransitTransfers = transfers.stream()
                .filter(t -> t.getStatus() == TransferStatus.DISPATCHED || t.getStatus() == TransferStatus.PARTIALLY_RECEIVED)
                .count();

        long dispatchedUnits = 0L;
        long receivedUnits = 0L;
        long nearExpiryRescued = 0L;

        Map<Long, long[]> hospitalAgg = new HashMap<>(); // [sentUnits, receivedUnits, nearExpiryRescued]
        for (Transfer t : transfers) {
            int dQty = t.getDispatchedQty() != null ? t.getDispatchedQty() : 0;
            int rQty = t.getReceivedQty();
            dispatchedUnits += dQty;
            receivedUnits += rQty;

            if (scopedHospitalId == null || scopedHospitalId.equals(t.getDonorHospitalId())) {
                hospitalAgg.computeIfAbsent(t.getDonorHospitalId(), k -> new long[3])[0] += dQty;
            }
            if (scopedHospitalId == null || scopedHospitalId.equals(t.getReceiverHospitalId())) {
                hospitalAgg.computeIfAbsent(t.getReceiverHospitalId(), k -> new long[3])[1] += rQty;
            }

            if (rQty > 0 && t.getDispatchedAt() != null) {
                LocalDate dispatchDate = t.getDispatchedAt().atZone(clock.getZone()).toLocalDate();
                LocalDate rescueCutoff = dispatchDate.plusDays(expiringDays);
                for (TransferBatchAllocation alloc : allocationRepository.findByTransferIdOrderByExpiryDateAscIdAsc(t.getId())) {
                    if (alloc.getQuantityReceived() > 0 && !alloc.getExpiryDate().isAfter(rescueCutoff)) {
                        nearExpiryRescued += alloc.getQuantityReceived();
                        if (scopedHospitalId == null || scopedHospitalId.equals(t.getReceiverHospitalId())) {
                            hospitalAgg.computeIfAbsent(t.getReceiverHospitalId(), k -> new long[3])[2] += alloc.getQuantityReceived();
                        }
                    }
                }
            }
        }

        List<StockMovement> movements = movementRepository.searchMovements(
                scopedHospitalId, null, null, null, null, null
        );
        Map<MovementType, long[]> movAgg = new HashMap<>(); // [count, absTotalUnits]
        for (StockMovement m : movements) {
            long[] bucket = movAgg.computeIfAbsent(m.getMovementType(), k -> new long[2]);
            bucket[0]++;
            bucket[1] += Math.abs(m.getQuantityDelta());
        }

        List<DashboardDtos.MovementTypeSummary> breakdown = java.util.Arrays.stream(MovementType.values())
                .map(mt -> {
                    long[] agg = movAgg.getOrDefault(mt, new long[2]);
                    return new DashboardDtos.MovementTypeSummary(mt.name(), agg[0], agg[1]);
                })
                .filter(s -> s.entryCount() > 0)
                .toList();

        List<DashboardDtos.HospitalTransferVolume> hospSeries = hospitals.stream()
                .map(h -> {
                    long[] agg = hospitalAgg.getOrDefault(h.getId(), new long[3]);
                    return new DashboardDtos.HospitalTransferVolume(h.getId(), h.getName(), agg[0], agg[1], agg[2]);
                })
                .toList();

        return new DashboardDtos.ReportsAnalyticsResponse(
                totalTransfers,
                completedTransfers,
                inTransitTransfers,
                dispatchedUnits,
                receivedUnits,
                nearExpiryRescued,
                movements.size(),
                breakdown,
                hospSeries
        );
    }

    private int defaultEstimationWindow() {
        return appProperties.alerts() != null && appProperties.alerts().estimationWindowDays() > 0
                ? appProperties.alerts().estimationWindowDays()
                : 14;
    }

    private int defaultExpiringDays() {
        return appProperties.alerts() != null && appProperties.alerts().expiringSoonDays() > 0
                ? appProperties.alerts().expiringSoonDays()
                : 45;
    }

    private int defaultStockoutRiskDays() {
        return appProperties.alerts() != null && appProperties.alerts().stockoutRiskDays() > 0
                ? appProperties.alerts().stockoutRiskDays()
                : 5;
    }

    private double defaultCriticalRatio() {
        return appProperties.alerts() != null && appProperties.alerts().criticalStockRatio() > 0
                ? appProperties.alerts().criticalStockRatio()
                : 0.25;
    }

    private double round2(double val) {
        return BigDecimal.valueOf(val).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
