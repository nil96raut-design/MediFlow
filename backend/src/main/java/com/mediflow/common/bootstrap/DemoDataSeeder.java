package com.mediflow.common.bootstrap;

import com.mediflow.alert.service.AlertEngineService;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.service.DemandForecastingService;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.redistribution.service.RedistributionService;
import com.mediflow.transfer.domain.Transfer;
import com.mediflow.transfer.domain.TransferBatchAllocation;
import com.mediflow.transfer.domain.TransferPriority;
import com.mediflow.transfer.domain.TransferReceipt;
import com.mediflow.transfer.domain.TransferStatus;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import com.mediflow.transfer.service.TransferQrSigner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Component
@Profile("!test")
public class DemoDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final int SYNTHETIC_HISTORY_DAYS = 105;

    private final HospitalRepository hospitalRepository;
    private final UserRepository userRepository;
    private final MedicineRepository medicineRepository;
    private final InventoryBatchRepository batchRepository;
    private final StockMovementRepository movementRepository;
    private final DailyConsumptionRepository consumptionRepository;
    private final AlertEngineService alertEngineService;
    private final DemandForecastingService forecastingService;
    private final RedistributionService redistributionService;
    private final TransferRepository transferRepository;
    private final TransferBatchAllocationRepository allocationRepository;
    private final TransferReceiptRepository receiptRepository;
    private final TransferQrSigner qrSigner;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final boolean demoEnabled;
    private final String demoUserPassword;

    public DemoDataSeeder(
            HospitalRepository hospitalRepository,
            UserRepository userRepository,
            MedicineRepository medicineRepository,
            InventoryBatchRepository batchRepository,
            StockMovementRepository movementRepository,
            DailyConsumptionRepository consumptionRepository,
            AlertEngineService alertEngineService,
            DemandForecastingService forecastingService,
            RedistributionService redistributionService,
            TransferRepository transferRepository,
            TransferBatchAllocationRepository allocationRepository,
            TransferReceiptRepository receiptRepository,
            TransferQrSigner qrSigner,
            PasswordEncoder passwordEncoder,
            Clock clock,
            @Value("${mediflow.demo.enabled:true}") boolean demoEnabled,
            @Value("${mediflow.demo.default-password:}") String demoUserPassword
    ) {
        this.hospitalRepository = hospitalRepository;
        this.userRepository = userRepository;
        this.medicineRepository = medicineRepository;
        this.batchRepository = batchRepository;
        this.movementRepository = movementRepository;
        this.consumptionRepository = consumptionRepository;
        this.alertEngineService = alertEngineService;
        this.forecastingService = forecastingService;
        this.redistributionService = redistributionService;
        this.transferRepository = transferRepository;
        this.allocationRepository = allocationRepository;
        this.receiptRepository = receiptRepository;
        this.qrSigner = qrSigner;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.demoEnabled = demoEnabled;
        this.demoUserPassword = demoUserPassword;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (!demoEnabled || hospitalRepository.count() > 0) {
            return;
        }
        if (demoUserPassword == null || demoUserPassword.isBlank()) {
            log.warn("DemoDataSeeder skipped: DEMO_USER_PASSWORD is not configured.");
            return;
        }

        // 1. Register three demo hospitals across NCR forming shortage, surplus, and balanced nodes
        Hospital cityGeneral = createHospital(
                "HOSP-DEL-01", "City General Hospital", "New Delhi", "Delhi",
                "28.613900", "77.209000", "pharmacy@citygeneral.med"
        );
        Hospital metroCare = createHospital(
                "HOSP-DEL-02", "Metro Care Hub", "Gurugram", "Haryana",
                "28.459500", "77.026600", "supply@metrocare.med"
        );
        Hospital sunrise = createHospital(
                "HOSP-DEL-03", "Sunrise District Hospital", "Faridabad", "Haryana",
                "28.408900", "77.317800", "pharmacy@sunrisedistrict.med"
        );

        String demoHash = passwordEncoder.encode(demoUserPassword);
        createUser(null, "coordinator@mediflow.ai", demoHash, "Arjun Deshmukh", UserRole.NETWORK_ADMIN);
        User cityAdmin = createUser(cityGeneral.getId(), "admin@citygeneral.med", demoHash, "Dr. Meera Nair", UserRole.HOSPITAL_ADMIN);
        User cityPharm = createUser(cityGeneral.getId(), "pharmacy@citygeneral.med", demoHash, "Anita Verma", UserRole.PHARMACIST);
        createUser(cityGeneral.getId(), "analyst@citygeneral.med", demoHash, "Priya Sharma", UserRole.ANALYST);

        User metroAdmin = createUser(metroCare.getId(), "admin@metrocare.med", demoHash, "Vikram Sethi", UserRole.HOSPITAL_ADMIN);
        User metroPharm = createUser(metroCare.getId(), "pharmacy@metrocare.med", demoHash, "Rohan Kulkarni", UserRole.PHARMACIST);

        createUser(sunrise.getId(), "admin@sunrisedistrict.med", demoHash, "Dr. Rajesh Verma", UserRole.HOSPITAL_ADMIN);
        User sunrisePharm = createUser(sunrise.getId(), "pharmacy@sunrisedistrict.med", demoHash, "Sonal Gupta", UserRole.PHARMACIST);

        // 2. Seed 5 canonical medicines
        Medicine amox = createMedicine("MED-AMOX-500-CAP", "Amoxicillin", "Moxikind 500", "CAPSULE", "500mg", "CAPSULES", "Antibiotic", StorageType.AMBIENT, 150, 15);
        Medicine insulin = createMedicine("MED-INS-100-VIAL", "Insulin Glargine", "Lantus", "VIAL", "100IU/mL", "VIALS", "Endocrine", StorageType.COLD_CHAIN, 60, 20);
        Medicine para = createMedicine("MED-PARA-650-TAB", "Paracetamol", "Dolo 650", "TABLET", "650mg", "TABLETS", "Analgesic", StorageType.AMBIENT, 400, 15);
        Medicine epin = createMedicine("MED-EPIN-1MG-AMP", "Epinephrine", "Adrenalin", "AMPOULE", "1mg/mL", "AMPOULES", "Emergency", StorageType.CONTROLLED, 40, 30);
        Medicine ceft = createMedicine("MED-CEFT-1G-VIAL", "Ceftriaxone", "Monocef 1g", "VIAL", "1g", "VIALS", "Antibiotic", StorageType.AMBIENT, 100, 20);

        LocalDate today = LocalDate.now(clock);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);

        // 3. Seed realistic batches + balanced immutable stock movements
        // City General: Shortage on Amoxicillin (42 vs 150 safety) & Insulin (18 vs 60 safety);
        // holds 60 Ceftriaxone received via the completed transfer below.
        InventoryBatch cityAmox = createBatch(cityGeneral.getId(), amox.getId(), "BATCH-AMX-2601", "MedLine Distributors", "Sun Pharma", today.minusMonths(2), today.plusDays(76), 80, 42, "8.50", BatchStatus.ACTIVE, now.minusSeconds(18000));
        createMovement(cityGeneral.getId(), amox.getId(), cityAmox.getId(), MovementType.OPENING_STOCK, 80, 80, "OPENING_STOCK", "BATCH-AMX-2601", cityAdmin.getId(), "Initial opening balance", now.minusSeconds(17500));
        createMovement(cityGeneral.getId(), amox.getId(), cityAmox.getId(), MovementType.CONSUMPTION, -38, 42, "CONSUMPTION", "BATCH-AMX-2601", cityPharm.getId(), "Ward: Emergency & OPD", now.minusSeconds(16000));

        InventoryBatch cityIns = createBatch(cityGeneral.getId(), insulin.getId(), "BATCH-INS-2604", "ColdChain BioLogistics", "Sanofi", today.minusMonths(1), today.plusDays(137), 18, 18, "340.00", BatchStatus.ACTIVE, now.minusSeconds(15000));
        createMovement(cityGeneral.getId(), insulin.getId(), cityIns.getId(), MovementType.PURCHASE_RECEIPT, 18, 18, "PURCHASE_RECEIPT", "PO-2026-441", cityPharm.getId(), "Cold-chain receipt verified", now.minusSeconds(14500));

        // Metro Care Hub: Donor surplus on Amoxicillin (including near-expiry rescue batch), Paracetamol, and Ceftriaxone
        InventoryBatch metroAmoxSoon = createBatch(metroCare.getId(), amox.getId(), "BATCH-AMX-2590", "MedLine Distributors", "Cipla Ltd", today.minusMonths(5), today.plusDays(34), 320, 320, "8.20", BatchStatus.ACTIVE, now.minusSeconds(21000));
        createMovement(metroCare.getId(), amox.getId(), metroAmoxSoon.getId(), MovementType.OPENING_STOCK, 320, 320, "OPENING_STOCK", "BATCH-AMX-2590", metroPharm.getId(), "Near-expiry reserve batch eligible for FEFO rescue", now.minusSeconds(20500));

        InventoryBatch metroAmoxFresh = createBatch(metroCare.getId(), amox.getId(), "BATCH-AMX-2612", "Apex Pharma Supply", "Sun Pharma", today.minusDays(20), today.plusDays(290), 480, 480, "8.40", BatchStatus.ACTIVE, now.minusSeconds(19000));
        createMovement(metroCare.getId(), amox.getId(), metroAmoxFresh.getId(), MovementType.PURCHASE_RECEIPT, 480, 480, "PURCHASE_RECEIPT", "PO-88412", metroPharm.getId(), "Quarterly bulk restock", now.minusSeconds(18500));

        InventoryBatch metroPara = createBatch(metroCare.getId(), para.getId(), "BATCH-PAR-2607", "Prime Meds Wholesale", "Micro Labs", today.minusMonths(1), today.plusDays(240), 1200, 1200, "1.80", BatchStatus.ACTIVE, now.minusSeconds(18000));
        createMovement(metroCare.getId(), para.getId(), metroPara.getId(), MovementType.OPENING_STOCK, 1200, 1200, "OPENING_STOCK", "BATCH-PAR-2607", metroPharm.getId(), "Regional buffer tablet stock", now.minusSeconds(17000));

        InventoryBatch metroCeft = createBatch(metroCare.getId(), ceft.getId(), "BATCH-CEF-2588", "Prime Meds Wholesale", "Aristo Pharma", today.minusMonths(3), today.plusDays(185), 220, 160, "61.50", BatchStatus.ACTIVE, now.minusSeconds(86400L * 4));
        createMovement(metroCare.getId(), ceft.getId(), metroCeft.getId(), MovementType.OPENING_STOCK, 220, 220, "OPENING_STOCK", "BATCH-CEF-2588", metroPharm.getId(), "Regional IV antibiotic buffer", now.minusSeconds(86400L * 4 - 300));

        // Sunrise District Hospital: Ceftriaxone surplus, Cold-Chain Insulin near-expiry surplus, and Epinephrine expired + critical stock alerts
        InventoryBatch sunriseCeft = createBatch(sunrise.getId(), ceft.getId(), "BATCH-CEF-2602", "Prime Meds Wholesale", "Aristo Pharma", today.minusMonths(2), today.plusDays(195), 320, 320, "62.00", BatchStatus.ACTIVE, now.minusSeconds(14000));
        createMovement(sunrise.getId(), ceft.getId(), sunriseCeft.getId(), MovementType.OPENING_STOCK, 320, 320, "OPENING_STOCK", "BATCH-CEF-2602", sunrisePharm.getId(), "District surgical antibiotic stock", now.minusSeconds(13500));

        InventoryBatch sunriseIns = createBatch(sunrise.getId(), insulin.getId(), "BATCH-INS-2605", "ColdChain BioLogistics", "Sanofi", today.minusMonths(4), today.plusDays(42), 220, 220, "335.00", BatchStatus.ACTIVE, now.minusSeconds(13000));
        createMovement(sunrise.getId(), insulin.getId(), sunriseIns.getId(), MovementType.OPENING_STOCK, 220, 220, "OPENING_STOCK", "BATCH-INS-2605", sunrisePharm.getId(), "Cold-chain buffer surplus", now.minusSeconds(12500));

        InventoryBatch sunriseEpinExpired = createBatch(sunrise.getId(), epin.getId(), "BATCH-EPI-2540", "LifeLine Imports", "Neon Labs", today.minusYears(1), today.minusDays(6), 25, 25, "48.00", BatchStatus.ACTIVE, now.minusSeconds(12000));
        createMovement(sunrise.getId(), epin.getId(), sunriseEpinExpired.getId(), MovementType.OPENING_STOCK, 25, 25, "OPENING_STOCK", "BATCH-EPI-2540", sunrisePharm.getId(), "Expired batch awaiting write-off", now.minusSeconds(11500));

        InventoryBatch sunriseEpinFresh = createBatch(sunrise.getId(), epin.getId(), "BATCH-EPI-2619", "LifeLine Imports", "Neon Labs", today.minusDays(15), today.plusDays(253), 22, 22, "49.00", BatchStatus.ACTIVE, now.minusSeconds(11000));
        createMovement(sunrise.getId(), epin.getId(), sunriseEpinFresh.getId(), MovementType.PURCHASE_RECEIPT, 22, 22, "PURCHASE_RECEIPT", "PO-2026-509", sunrisePharm.getId(), "Emergency ICU restock", now.minusSeconds(10500));

        // 4. Seed completed demonstration transfer (Metro Care Hub -> City General, 60 vials Ceftriaxone RECEIVED via QR)
        seedCompletedDemoTransfer(today, now, metroCare, cityGeneral, ceft, metroCeft, metroAdmin, metroPharm, cityPharm, cityAdmin);

        // 5. Seed 105 days (90-120 day horizon) of deterministic synthetic daily consumptions across primary hospital-medicine pairs
        List<DailyConsumption> consumptions = new ArrayList<>(SYNTHETIC_HISTORY_DAYS * 5 + 2);
        for (int dayIdx = 0; dayIdx < SYNTHETIC_HISTORY_DAYS; dayIdx++) {
            LocalDate date = today.minusDays(SYNTHETIC_HISTORY_DAYS - 1L - dayIdx);
            Instant recordedAt = now.minusSeconds((long) (SYNTHETIC_HISTORY_DAYS - dayIdx) * 3600L);

            int amoxCityQty = deterministicSeries(dayIdx, 31, 4, 3);
            int insCityQty = deterministicSeries(dayIdx, 8, 2, 1);
            int paraMetroQty = deterministicSeries(dayIdx, 58, 7, 5);
            int amoxMetroQty = deterministicSeries(dayIdx, 12, 3, 2);
            int ceftSunriseQty = deterministicSeries(dayIdx, 11, 2, 1);

            consumptions.add(buildConsumption(cityGeneral.getId(), amox.getId(), date, amoxCityQty, "Emergency & OPD", "105d historical shift consumption", cityPharm.getId(), recordedAt));
            consumptions.add(buildConsumption(cityGeneral.getId(), insulin.getId(), date, insCityQty, "Endocrinology", "Ward cold-chain dispensing", cityPharm.getId(), recordedAt));
            consumptions.add(buildConsumption(metroCare.getId(), para.getId(), date, paraMetroQty, "General Ward", "Daily inpatient analgesic usage", metroPharm.getId(), recordedAt));
            consumptions.add(buildConsumption(metroCare.getId(), amox.getId(), date, amoxMetroQty, "Internal Medicine", "Inpatient antibiotic dispensing", metroPharm.getId(), recordedAt));
            consumptions.add(buildConsumption(sunrise.getId(), ceft.getId(), date, ceftSunriseQty, "Surgical Ward", "Routine IV prophylaxis", sunrisePharm.getId(), recordedAt));
        }
        // Sparse entry on Epinephrine so LOW/UNAVAILABLE forecast confidence tiers are also visible
        consumptions.add(buildConsumption(sunrise.getId(), epin.getId(), today, 6, "Trauma ICU", "Emergency resuscitation usage", sunrisePharm.getId(), now.minusSeconds(2400)));
        consumptionRepository.saveAll(consumptions);

        // 6. Trigger deterministic alert evaluation, 105-day demand forecasting, and redistribution matching
        alertEngineService.evaluateAllAlerts();
        forecastingService.recalculateAllSystemForecasts();
        redistributionService.generateSystemRecommendations();

        // 7. Seed 1 pending transfer request ready for live Approval -> Opaque QR -> Tracking -> Dispatch -> Receipt demo
        Transfer pendingTransfer = new Transfer();
        pendingTransfer.setTransferNumber("TRF-" + today.getYear() + "-00002");
        pendingTransfer.setDonorHospitalId(sunrise.getId());
        pendingTransfer.setReceiverHospitalId(cityGeneral.getId());
        pendingTransfer.setMedicineId(ceft.getId());
        pendingTransfer.setRequestedQty(25);
        pendingTransfer.setReceivedQty(0);
        pendingTransfer.setStatus(TransferStatus.REQUESTED);
        pendingTransfer.setPriority(TransferPriority.HIGH);
        pendingTransfer.setReason("Prophylactic surgical antibiotic buffer for City General");
        pendingTransfer.setIdempotencyKey("demo-seed-trf-00002");
        pendingTransfer.setRequestedBy(cityPharm.getId());
        transferRepository.save(pendingTransfer);

        log.info("DemoDataSeeder populated 3 hospitals, 105-day consumptions ({} records), forecasts, alerts, completed transfer TRF-{}-00001, and pending transfer TRF-{}-00002.",
                consumptions.size(), today.getYear(), today.getYear());
    }

    private void seedCompletedDemoTransfer(
            LocalDate today,
            Instant now,
            Hospital donor,
            Hospital receiver,
            Medicine medicine,
            InventoryBatch donorBatch,
            User donorAdmin,
            User donorPharm,
            User receiverPharm,
            User receiverAdmin
    ) {
        String trfNumber = "TRF-" + today.getYear() + "-00001";
        String opaqueCode = "MFT-DEMO-7K9P-4X2R";
        Instant approvedAt = now.minusSeconds(86400L * 2 + 3600L);
        Instant dispatchedAt = now.minusSeconds(86400L * 2);
        Instant receivedAt = now.minusSeconds(86400L);

        Transfer trf = new Transfer();
        trf.setTransferNumber(trfNumber);
        trf.setDonorHospitalId(donor.getId());
        trf.setReceiverHospitalId(receiver.getId());
        trf.setMedicineId(medicine.getId());
        trf.setRequestedQty(60);
        trf.setDispatchedQty(60);
        trf.setReceivedQty(60);
        trf.setStatus(TransferStatus.RECEIVED);
        trf.setPriority(TransferPriority.HIGH);
        trf.setReason("Completed surgical ward replenishment verified via QR tracking");
        trf.setReceiptNotes("All 60 vials intact; seal verified on arrival");
        trf.setIdempotencyKey("demo-seed-trf-00001");
        trf.setDispatchIdempotencyKey("demo-seed-dispatch-00001");
        trf.setRequestedBy(receiverPharm.getId());
        trf.setApprovedBy(donorAdmin.getId());
        trf.setApprovedAt(approvedAt);
        trf.setDispatchedBy(donorPharm.getId());
        trf.setDispatchedAt(dispatchedAt);
        trf.setReceivedBy(receiverPharm.getId());
        trf.setReceivedAt(receivedAt);
        trf.setQrVerifiedAt(receivedAt);
        trf.setQrToken(opaqueCode);
        trf = transferRepository.save(trf);

        trf.setQrSignature(qrSigner.sign(trf, opaqueCode, dispatchedAt));
        trf = transferRepository.save(trf);

        InventoryBatch receiverBatch = createBatch(
                receiver.getId(), medicine.getId(), donorBatch.getBatchNumber(),
                donorBatch.getSupplierName(), donorBatch.getManufacturerName(),
                donorBatch.getManufactureDate(), donorBatch.getExpiryDate(),
                60, 60, donorBatch.getUnitCost().toPlainString(), BatchStatus.ACTIVE, receivedAt
        );

        TransferBatchAllocation alloc = new TransferBatchAllocation();
        alloc.setTransferId(trf.getId());
        alloc.setDonorBatchId(donorBatch.getId());
        alloc.setReceiverBatchId(receiverBatch.getId());
        alloc.setBatchNumber(donorBatch.getBatchNumber());
        alloc.setSupplierName(donorBatch.getSupplierName());
        alloc.setManufacturerName(donorBatch.getManufacturerName());
        alloc.setManufactureDate(donorBatch.getManufactureDate());
        alloc.setExpiryDate(donorBatch.getExpiryDate());
        alloc.setUnitCost(donorBatch.getUnitCost());
        alloc.setQuantityAllocated(60);
        alloc.setQuantityReceived(60);
        alloc.setCreatedAt(dispatchedAt);
        allocationRepository.save(alloc);

        TransferReceipt receipt = new TransferReceipt();
        receipt.setTransferId(trf.getId());
        receipt.setIdempotencyKey("demo-seed-rcpt-00001");
        receipt.setQuantityReceived(60);
        receipt.setVerifiedByQr(true);
        receipt.setReceivedBy(receiverPharm.getId());
        receipt.setNotes("QR verified dock arrival · 60 VIALS credited");
        receipt.setReceivedAt(receivedAt);
        receiptRepository.save(receipt);

        createMovement(donor.getId(), medicine.getId(), donorBatch.getId(), MovementType.TRANSFER_DISPATCH_OUT, -60, 160, "TRANSFER", trfNumber, donorPharm.getId(), "Dispatched via FEFO to " + receiver.getName(), dispatchedAt);
        createMovement(receiver.getId(), medicine.getId(), receiverBatch.getId(), MovementType.TRANSFER_RECEIPT_IN, 60, 60, "TRANSFER", trfNumber, receiverAdmin.getId(), "Received via QR from " + donor.getName(), receivedAt);
    }

    private static int deterministicSeries(int dayIdx, int baseline, int amplitude, int slopeCap) {
        int weeklyWave = (dayIdx % 7) - 3;
        int cycleNoise = ((dayIdx * 3) % (amplitude + 1)) - (amplitude / 2);
        int recentTrend = (dayIdx * slopeCap) / SYNTHETIC_HISTORY_DAYS;
        return Math.max(1, baseline + (weeklyWave * amplitude / 4) + cycleNoise + recentTrend);
    }

    private Hospital createHospital(String code, String name, String city, String state, String lat, String lon, String email) {
        Hospital h = new Hospital();
        h.setHospitalCode(code);
        h.setName(name);
        h.setCity(city);
        h.setState(state);
        h.setLatitude(new BigDecimal(lat));
        h.setLongitude(new BigDecimal(lon));
        h.setContactEmail(email);
        h.setActive(true);
        return hospitalRepository.save(h);
    }

    private User createUser(Long hospitalId, String email, String hash, String name, UserRole role) {
        User u = new User();
        u.setHospitalId(hospitalId);
        u.setEmail(email);
        u.setPasswordHash(hash);
        u.setFullName(name);
        u.setRole(role);
        u.setActive(true);
        return userRepository.save(u);
    }

    private Medicine createMedicine(String code, String generic, String brand, String form, String strength, String unit, String category, StorageType storage, int safety, int shelfDays) {
        Medicine m = new Medicine();
        m.setMedicineCode(code);
        m.setGenericName(generic);
        m.setBrandName(brand);
        m.setDosageForm(form);
        m.setStrength(strength);
        m.setUnitOfMeasure(unit);
        m.setCategory(category);
        m.setStorageType(storage);
        m.setDefaultSafetyStockQty(safety);
        m.setMinShelfLifeDays(shelfDays);
        m.setActive(true);
        return medicineRepository.save(m);
    }

    private InventoryBatch createBatch(Long hospitalId, Long medicineId, String batchNo, String supplier, String manufacturer, LocalDate mfg, LocalDate exp, int initialQty, int qtyOnHand, String unitCost, BatchStatus status, Instant receivedAt) {
        InventoryBatch b = new InventoryBatch();
        b.setHospitalId(hospitalId);
        b.setMedicineId(medicineId);
        b.setBatchNumber(batchNo);
        b.setSupplierName(supplier);
        b.setManufacturerName(manufacturer);
        b.setManufactureDate(mfg);
        b.setExpiryDate(exp);
        b.setInitialQuantity(initialQty);
        b.setQuantityOnHand(qtyOnHand);
        b.setUnitCost(new BigDecimal(unitCost));
        b.setStatus(status);
        b.setReceivedAt(receivedAt);
        return batchRepository.save(b);
    }

    private void createMovement(Long hospitalId, Long medicineId, Long batchId, MovementType type, int delta, int balanceAfter, String refType, String refCode, Long userId, String notes, Instant createdAt) {
        StockMovement m = new StockMovement();
        m.setHospitalId(hospitalId);
        m.setMedicineId(medicineId);
        m.setBatchId(batchId);
        m.setMovementType(type);
        m.setQuantityDelta(delta);
        m.setBalanceAfter(balanceAfter);
        m.setReferenceType(refType);
        m.setReferenceId(batchId);
        m.setReferenceCode(refCode);
        m.setPerformedBy(userId);
        m.setNotes(notes);
        m.setCreatedAt(createdAt);
        movementRepository.save(m);
    }

    private DailyConsumption buildConsumption(Long hospitalId, Long medicineId, LocalDate date, int qty, String ward, String notes, Long userId, Instant createdAt) {
        DailyConsumption dc = new DailyConsumption();
        dc.setHospitalId(hospitalId);
        dc.setMedicineId(medicineId);
        dc.setConsumptionDate(date);
        dc.setQuantityConsumed(qty);
        dc.setWardOrDepartment(ward);
        dc.setNotes(notes);
        dc.setRecordedBy(userId);
        dc.setCreatedAt(createdAt);
        return dc;
    }
}
