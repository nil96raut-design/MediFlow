package com.mediflow.inventory.service;

import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.catalog.service.MedicineService;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.service.StockLedgerService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class InventoryService {

    private static final int EXPIRING_SOON_DAYS = 45;

    private final InventoryBatchRepository batchRepository;
    private final MedicineRepository medicineRepository;
    private final MedicineService medicineService;
    private final HospitalRepository hospitalRepository;
    private final StockLedgerService ledgerService;
    private final HospitalAccessGuard accessGuard;
    private final Clock clock;

    public InventoryService(
            InventoryBatchRepository batchRepository,
            MedicineRepository medicineRepository,
            MedicineService medicineService,
            HospitalRepository hospitalRepository,
            StockLedgerService ledgerService,
            HospitalAccessGuard accessGuard,
            Clock clock
    ) {
        this.batchRepository = batchRepository;
        this.medicineRepository = medicineRepository;
        this.medicineService = medicineService;
        this.hospitalRepository = hospitalRepository;
        this.ledgerService = ledgerService;
        this.accessGuard = accessGuard;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<InventoryDtos.BatchResponse> listBatches(
            Long requestedHospitalId,
            Long medicineId,
            BatchStatus status,
            Integer expiringWithinDays,
            String query
    ) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(requestedHospitalId);
        LocalDate today = LocalDate.now(clock);
        LocalDate expiryCutoff = (expiringWithinDays != null && expiringWithinDays > 0)
                ? today.plusDays(expiringWithinDays)
                : null;

        List<InventoryBatch> batches = batchRepository.searchBatches(
                scopedHospitalId, medicineId, status, today, expiryCutoff
        );
        if (batches.isEmpty()) {
            return List.of();
        }

        Map<Long, Hospital> hospitals = loadHospitalMap(batches);
        Map<Long, Medicine> medicines = loadMedicineMap(batches);
        String normalizedQuery = query != null ? query.trim().toLowerCase() : "";

        return batches.stream()
                .map(b -> toBatchResponse(b, hospitals.get(b.getHospitalId()), medicines.get(b.getMedicineId()), today))
                .filter(dto -> normalizedQuery.isEmpty()
                        || dto.batchNumber().toLowerCase().contains(normalizedQuery)
                        || dto.medicineName().toLowerCase().contains(normalizedQuery)
                        || dto.medicineCode().toLowerCase().contains(normalizedQuery)
                        || dto.supplierName().toLowerCase().contains(normalizedQuery)
                        || dto.manufacturerName().toLowerCase().contains(normalizedQuery))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<InventoryDtos.InventorySummaryResponse> summarizeInventory(Long requestedHospitalId) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(requestedHospitalId);
        LocalDate today = LocalDate.now(clock);
        LocalDate soonCutoff = today.plusDays(EXPIRING_SOON_DAYS);

        List<InventoryBatch> batches = batchRepository.searchBatches(scopedHospitalId, null, null, today, null);
        if (batches.isEmpty()) {
            return List.of();
        }

        Map<Long, Hospital> hospitals = loadHospitalMap(batches);
        Map<Long, Medicine> medicines = loadMedicineMap(batches);

        Map<String, List<InventoryBatch>> grouped = batches.stream().collect(Collectors.groupingBy(
                b -> b.getHospitalId() + ":" + b.getMedicineId(),
                LinkedHashMap::new,
                Collectors.toList()
        ));

        return grouped.values().stream().map(group -> {
            InventoryBatch sample = group.get(0);
            Hospital hospital = hospitals.get(sample.getHospitalId());
            Medicine med = medicines.get(sample.getMedicineId());
            int safety = med != null ? med.getDefaultSafetyStockQty() : 0;

            int usable = 0;
            int expired = 0;
            int expiringSoon = 0;
            int activeCount = 0;

            for (InventoryBatch b : group) {
                boolean dateExpired = !b.getExpiryDate().isAfter(today);
                if (b.getStatus() == BatchStatus.EXPIRED || dateExpired) {
                    expired += b.getQuantityOnHand();
                } else if (b.getStatus() == BatchStatus.ACTIVE && b.getQuantityOnHand() > 0) {
                    usable += b.getQuantityOnHand();
                    activeCount++;
                    if (!b.getExpiryDate().isAfter(soonCutoff)) {
                        expiringSoon += b.getQuantityOnHand();
                    }
                }
            }

            String health = usable == 0 || usable < safety
                    ? "CRITICAL"
                    : usable < safety * 2 ? "LOW" : "HEALTHY";

            return new InventoryDtos.InventorySummaryResponse(
                    sample.getHospitalId(),
                    hospital != null ? hospital.getName() : "Hospital #" + sample.getHospitalId(),
                    sample.getMedicineId(),
                    med != null ? med.getMedicineCode() : "-",
                    med != null ? formatMedicineName(med) : "-",
                    med != null ? med.getUnitOfMeasure() : "-",
                    usable,
                    expired,
                    expiringSoon,
                    activeCount,
                    safety,
                    health
            );
        }).toList();
    }

    @Transactional
    public InventoryDtos.StockOperationResponse recordOpeningStock(InventoryDtos.OpeningStockRequest request) {
        Long hospitalId = accessGuard.requireHospitalContext();
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        LocalDate today = LocalDate.now(clock);

        validateBatchDates(request.manufactureDate(), request.expiryDate(), today);
        Medicine medicine = requireActiveMedicine(request.medicineId());
        String batchNumber = request.batchNumber().trim().toUpperCase();

        if (batchRepository.existsByHospitalIdAndMedicineIdAndBatchNumberIgnoreCase(
                hospitalId, medicine.getId(), batchNumber)) {
            throw new DomainException(
                    ErrorCode.DUPLICATE_RESOURCE,
                    "Batch already exists for this hospital and medicine: " + batchNumber
            );
        }

        InventoryBatch batch = new InventoryBatch();
        batch.setHospitalId(hospitalId);
        batch.setMedicineId(medicine.getId());
        batch.setBatchNumber(batchNumber);
        batch.setSupplierName(request.supplierName().trim());
        batch.setManufacturerName(request.manufacturerName().trim());
        batch.setManufactureDate(request.manufactureDate());
        batch.setExpiryDate(request.expiryDate());
        batch.setInitialQuantity(request.quantity());
        batch.setQuantityOnHand(request.quantity());
        batch.setUnitCost(request.unitCost());
        batch.setStatus(BatchStatus.ACTIVE);
        batch.setReceivedAt(clock.instant());

        InventoryBatch saved = batchRepository.save(batch);
        StockMovement movement = ledgerService.recordMovement(
                saved,
                MovementType.OPENING_STOCK,
                request.quantity(),
                saved.getQuantityOnHand(),
                "OPENING_STOCK",
                saved.getId(),
                batchNumber,
                principal.userId(),
                request.notes() != null && !request.notes().isBlank() ? request.notes().trim() : "Opening stock intake"
        );

        return new InventoryDtos.StockOperationResponse(
                MovementType.OPENING_STOCK.name(),
                request.quantity(),
                List.of(new InventoryDtos.MovementLine(
                        movement.getId(), saved.getId(), saved.getBatchNumber(),
                        movement.getQuantityDelta(), movement.getBalanceAfter()))
        );
    }

    @Transactional
    public InventoryDtos.StockOperationResponse recordPurchaseReceipt(InventoryDtos.PurchaseReceiptRequest request) {
        Long hospitalId = accessGuard.requireHospitalContext();
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        LocalDate today = LocalDate.now(clock);

        validateBatchDates(request.manufactureDate(), request.expiryDate(), today);
        Medicine medicine = requireActiveMedicine(request.medicineId());
        String batchNumber = request.batchNumber().trim().toUpperCase();

        InventoryBatch batch = batchRepository
                .findByHospitalMedicineAndBatchForUpdate(hospitalId, medicine.getId(), batchNumber)
                .map(existing -> {
                    if (existing.getStatus() == BatchStatus.EXPIRED || !existing.getExpiryDate().isAfter(today)) {
                        throw new DomainException(
                                ErrorCode.EXPIRED_BATCH_PROHIBITED,
                                "Cannot receive stock into an expired batch: " + batchNumber
                        );
                    }
                    if (!Objects.equals(existing.getExpiryDate(), request.expiryDate())
                            || !Objects.equals(existing.getManufactureDate(), request.manufactureDate())) {
                        throw new DomainException(
                                ErrorCode.INVALID_BATCH_DATES,
                                "Purchase receipt dates do not match existing batch metadata for " + batchNumber
                        );
                    }
                    existing.setInitialQuantity(existing.getInitialQuantity() + request.quantity());
                    existing.setQuantityOnHand(existing.getQuantityOnHand() + request.quantity());
                    existing.setSupplierName(request.supplierName().trim());
                    existing.setManufacturerName(request.manufacturerName().trim());
                    existing.setUnitCost(request.unitCost());
                    existing.setStatus(BatchStatus.ACTIVE);
                    return batchRepository.save(existing);
                })
                .orElseGet(() -> {
                    InventoryBatch fresh = new InventoryBatch();
                    fresh.setHospitalId(hospitalId);
                    fresh.setMedicineId(medicine.getId());
                    fresh.setBatchNumber(batchNumber);
                    fresh.setSupplierName(request.supplierName().trim());
                    fresh.setManufacturerName(request.manufacturerName().trim());
                    fresh.setManufactureDate(request.manufactureDate());
                    fresh.setExpiryDate(request.expiryDate());
                    fresh.setInitialQuantity(request.quantity());
                    fresh.setQuantityOnHand(request.quantity());
                    fresh.setUnitCost(request.unitCost());
                    fresh.setStatus(BatchStatus.ACTIVE);
                    fresh.setReceivedAt(clock.instant());
                    return batchRepository.save(fresh);
                });

        String refCode = request.referenceCode() != null && !request.referenceCode().isBlank()
                ? request.referenceCode().trim()
                : batchNumber;
        String notes = request.notes() != null && !request.notes().isBlank()
                ? request.notes().trim()
                : "Purchase receipt from " + request.supplierName().trim();

        StockMovement movement = ledgerService.recordMovement(
                batch,
                MovementType.PURCHASE_RECEIPT,
                request.quantity(),
                batch.getQuantityOnHand(),
                "PURCHASE_RECEIPT",
                batch.getId(),
                refCode,
                principal.userId(),
                notes
        );

        return new InventoryDtos.StockOperationResponse(
                MovementType.PURCHASE_RECEIPT.name(),
                request.quantity(),
                List.of(new InventoryDtos.MovementLine(
                        movement.getId(), batch.getId(), batch.getBatchNumber(),
                        movement.getQuantityDelta(), movement.getBalanceAfter()))
        );
    }

    @Transactional
    public InventoryDtos.StockOperationResponse recordConsumption(InventoryDtos.ConsumptionRequest request) {
        Long hospitalId = accessGuard.requireHospitalContext();
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        LocalDate today = LocalDate.now(clock);

        medicineService.findEntityOrThrow(request.medicineId());
        List<InventoryDtos.MovementLine> lines = new ArrayList<>();

        String noteText = buildConsumptionNotes(request);

        if (request.batchId() != null) {
            InventoryBatch batch = batchRepository.findByIdForUpdate(request.batchId())
                    .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Batch not found."));
            accessGuard.assertHospitalAccess(batch.getHospitalId());

            if (!Objects.equals(batch.getMedicineId(), request.medicineId())) {
                throw new DomainException(ErrorCode.VALIDATION_ERROR, "Batch does not belong to specified medicine.");
            }
            if (batch.getStatus() == BatchStatus.EXPIRED || !batch.getExpiryDate().isAfter(today)) {
                throw new DomainException(ErrorCode.EXPIRED_BATCH_PROHIBITED, "Cannot consume from an expired batch.");
            }
            if (batch.getQuantityOnHand() < request.quantity()) {
                throw new DomainException(ErrorCode.INSUFFICIENT_USABLE_STOCK,
                        "Insufficient batch stock. Available: " + batch.getQuantityOnHand());
            }

            deductBatchAndRecord(batch, request.quantity(), noteText, principal.userId(), lines);
        } else {
            List<InventoryBatch> fefoBatches = batchRepository.findUsableBatchesFefoForUpdate(
                    hospitalId, request.medicineId(), BatchStatus.ACTIVE, today
            );
            int totalUsable = fefoBatches.stream().mapToInt(InventoryBatch::getQuantityOnHand).sum();
            if (totalUsable < request.quantity()) {
                throw new DomainException(
                        ErrorCode.INSUFFICIENT_USABLE_STOCK,
                        "Insufficient non-expired usable stock. Available: " + totalUsable
                                + ", requested: " + request.quantity()
                );
            }

            int remaining = request.quantity();
            for (InventoryBatch batch : fefoBatches) {
                if (remaining == 0) break;
                int deduct = Math.min(remaining, batch.getQuantityOnHand());
                deductBatchAndRecord(batch, deduct, noteText, principal.userId(), lines);
                remaining -= deduct;
            }
        }

        return new InventoryDtos.StockOperationResponse(
                MovementType.CONSUMPTION.name(),
                -request.quantity(),
                lines
        );
    }

    @Transactional
    public InventoryDtos.StockOperationResponse recordAdjustment(InventoryDtos.StockAdjustmentRequest request) {
        accessGuard.requireHospitalContext();
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        LocalDate today = LocalDate.now(clock);

        int delta = request.quantityDelta();
        if (delta == 0) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Adjustment quantityDelta must be non-zero.");
        }

        InventoryBatch batch = batchRepository.findByIdForUpdate(request.batchId())
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Batch not found."));
        accessGuard.assertHospitalAccess(batch.getHospitalId());

        boolean dateExpired = batch.getStatus() == BatchStatus.EXPIRED || !batch.getExpiryDate().isAfter(today);
        if (delta > 0 && dateExpired) {
            throw new DomainException(
                    ErrorCode.EXPIRED_BATCH_PROHIBITED,
                    "Cannot positively adjust or restock an expired batch."
            );
        }

        int updatedQty = batch.getQuantityOnHand() + delta;
        if (updatedQty < 0) {
            throw new DomainException(
                    ErrorCode.INSUFFICIENT_USABLE_STOCK,
                    "Adjustment would cause negative inventory. Current balance: " + batch.getQuantityOnHand()
            );
        }

        batch.setQuantityOnHand(updatedQty);
        if (batch.getStatus() != BatchStatus.QUARANTINED && batch.getStatus() != BatchStatus.EXPIRED) {
            batch.setStatus(updatedQty == 0 ? BatchStatus.DEPLETED : BatchStatus.ACTIVE);
        }
        InventoryBatch saved = batchRepository.save(batch);

        String refCode = request.referenceCode() != null && !request.referenceCode().isBlank()
                ? request.referenceCode().trim()
                : saved.getBatchNumber();

        StockMovement movement = ledgerService.recordMovement(
                saved,
                MovementType.ADJUSTMENT,
                delta,
                updatedQty,
                "ADJUSTMENT",
                saved.getId(),
                refCode,
                principal.userId(),
                request.reason().trim()
        );

        return new InventoryDtos.StockOperationResponse(
                MovementType.ADJUSTMENT.name(),
                delta,
                List.of(new InventoryDtos.MovementLine(
                        movement.getId(), saved.getId(), saved.getBatchNumber(),
                        movement.getQuantityDelta(), movement.getBalanceAfter()))
        );
    }

    @Transactional
    public InventoryDtos.StockOperationResponse writeOffExpiredBatch(Long batchId, String reason) {
        accessGuard.requireHospitalContext();
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        LocalDate today = LocalDate.now(clock);

        InventoryBatch batch = batchRepository.findByIdForUpdate(batchId)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Batch not found."));
        accessGuard.assertHospitalAccess(batch.getHospitalId());

        if (batch.getExpiryDate().isAfter(today)) {
            throw new DomainException(
                    ErrorCode.INVALID_BATCH_DATES,
                    "Only expired batches (expiryDate <= today) can be written off as expired."
            );
        }
        int existingQty = batch.getQuantityOnHand();
        if (existingQty <= 0) {
            batch.setStatus(BatchStatus.EXPIRED);
            batchRepository.save(batch);
            return new InventoryDtos.StockOperationResponse(MovementType.EXPIRED_WRITE_OFF.name(), 0, List.of());
        }

        batch.setQuantityOnHand(0);
        batch.setStatus(BatchStatus.EXPIRED);
        InventoryBatch saved = batchRepository.save(batch);

        StockMovement movement = ledgerService.recordMovement(
                saved,
                MovementType.EXPIRED_WRITE_OFF,
                -existingQty,
                0,
                "EXPIRY_WRITE_OFF",
                saved.getId(),
                saved.getBatchNumber(),
                principal.userId(),
                (reason != null && !reason.isBlank()) ? reason.trim() : "Expired batch write-off"
        );

        return new InventoryDtos.StockOperationResponse(
                MovementType.EXPIRED_WRITE_OFF.name(),
                -existingQty,
                List.of(new InventoryDtos.MovementLine(
                        movement.getId(), saved.getId(), saved.getBatchNumber(),
                        movement.getQuantityDelta(), movement.getBalanceAfter()))
        );
    }

    private void deductBatchAndRecord(
            InventoryBatch batch,
            int deductQty,
            String notes,
            Long userId,
            List<InventoryDtos.MovementLine> lines
    ) {
        int newBalance = batch.getQuantityOnHand() - deductQty;
        if (newBalance < 0) {
            throw new DomainException(ErrorCode.INSUFFICIENT_USABLE_STOCK, "Negative stock prevented.");
        }
        batch.setQuantityOnHand(newBalance);
        if (newBalance == 0) {
            batch.setStatus(BatchStatus.DEPLETED);
        }
        InventoryBatch saved = batchRepository.save(batch);

        StockMovement movement = ledgerService.recordMovement(
                saved,
                MovementType.CONSUMPTION,
                -deductQty,
                newBalance,
                "CONSUMPTION",
                saved.getId(),
                saved.getBatchNumber(),
                userId,
                notes
        );
        lines.add(new InventoryDtos.MovementLine(
                movement.getId(), saved.getId(), saved.getBatchNumber(),
                movement.getQuantityDelta(), movement.getBalanceAfter()
        ));
    }

    private void validateBatchDates(LocalDate manufactureDate, LocalDate expiryDate, LocalDate today) {
        if (manufactureDate.isAfter(today)) {
            throw new DomainException(
                    ErrorCode.INVALID_BATCH_DATES,
                    "Manufacture date cannot be in the future."
            );
        }
        if (!expiryDate.isAfter(manufactureDate)) {
            throw new DomainException(
                    ErrorCode.INVALID_BATCH_DATES,
                    "Expiry date must be strictly after manufacture date."
            );
        }
        if (!expiryDate.isAfter(today)) {
            throw new DomainException(
                    ErrorCode.EXPIRED_BATCH_PROHIBITED,
                    "Cannot intake an expired batch (expiry date must be in the future)."
            );
        }
    }

    private Medicine requireActiveMedicine(Long medicineId) {
        Medicine med = medicineService.findEntityOrThrow(medicineId);
        if (!med.isActive()) {
            throw new DomainException(ErrorCode.INVALID_STATE_TRANSITION, "Cannot record stock for an inactive medicine.");
        }
        return med;
    }

    private String buildConsumptionNotes(InventoryDtos.ConsumptionRequest request) {
        String ward = request.wardOrDepartment() != null ? request.wardOrDepartment().trim() : "";
        String notes = request.notes() != null ? request.notes().trim() : "";
        if (!ward.isEmpty() && !notes.isEmpty()) {
            return ward + " — " + notes;
        }
        if (!ward.isEmpty()) return "Ward: " + ward;
        if (!notes.isEmpty()) return notes;
        return "Daily consumption deduction (FEFO)";
    }

    private Map<Long, Hospital> loadHospitalMap(List<InventoryBatch> batches) {
        return hospitalRepository.findAllById(
                batches.stream().map(InventoryBatch::getHospitalId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(Hospital::getId, Function.identity()));
    }

    private Map<Long, Medicine> loadMedicineMap(List<InventoryBatch> batches) {
        return medicineRepository.findAllById(
                batches.stream().map(InventoryBatch::getMedicineId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(Medicine::getId, Function.identity()));
    }

    private InventoryDtos.BatchResponse toBatchResponse(
            InventoryBatch b,
            Hospital h,
            Medicine m,
            LocalDate today
    ) {
        long daysRemaining = ChronoUnit.DAYS.between(today, b.getExpiryDate());
        BatchStatus effectiveStatus = (b.getStatus() == BatchStatus.ACTIVE && daysRemaining <= 0)
                ? BatchStatus.EXPIRED
                : b.getStatus();
        boolean expiringSoon = effectiveStatus == BatchStatus.ACTIVE
                && b.getQuantityOnHand() > 0
                && daysRemaining <= EXPIRING_SOON_DAYS;

        return new InventoryDtos.BatchResponse(
                b.getId(),
                b.getHospitalId(),
                h != null ? h.getName() : "Hospital #" + b.getHospitalId(),
                b.getMedicineId(),
                m != null ? m.getMedicineCode() : "-",
                m != null ? formatMedicineName(m) : "-",
                m != null ? m.getBrandName() : "-",
                m != null ? m.getUnitOfMeasure() : "-",
                b.getBatchNumber(),
                b.getSupplierName(),
                b.getManufacturerName(),
                b.getManufactureDate(),
                b.getExpiryDate(),
                daysRemaining,
                expiringSoon,
                b.getInitialQuantity(),
                b.getQuantityOnHand(),
                m != null ? m.getDefaultSafetyStockQty() : 0,
                b.getUnitCost(),
                effectiveStatus,
                b.getReceivedAt()
        );
    }

    private String formatMedicineName(Medicine m) {
        return m.getGenericName() + " " + m.getStrength() + " (" + m.getDosageForm() + ")";
    }
}
