package com.mediflow.transfer;

import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.repository.DemandForecastRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import com.mediflow.transfer.dto.TransferDtos;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import com.mediflow.transfer.service.TransferService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class TransferConcurrencyTest {

    @Autowired private TransferService transferService;
    @Autowired private TransferReceiptRepository receiptRepository;
    @Autowired private TransferBatchAllocationRepository allocationRepository;
    @Autowired private TransferRepository transferRepository;
    @Autowired private RedistributionRecommendationRepository recommendationRepository;
    @Autowired private DemandForecastRepository forecastRepository;
    @Autowired private HospitalMedicinePolicyRepository policyRepository;
    @Autowired private AlertRepository alertRepository;
    @Autowired private DailyConsumptionRepository consumptionRepository;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private MedicineRepository medicineRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private HospitalRepository hospitalRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private Clock clock;

    private Hospital donorHosp;
    private Hospital receiverHosp;
    private Medicine med;
    private User donorAdmin;
    private User donorPharm;
    private User receiverPharm;
    private InventoryBatch donorBatch;

    @BeforeEach
    void setUp() {
        cleanAll();

        donorHosp = saveHospital("HOSP-C1", "Donor Concurrency", "28.45", "77.02");
        receiverHosp = saveHospital("HOSP-C2", "Receiver Concurrency", "28.61", "77.20");

        donorAdmin = saveUser(donorHosp.getId(), "ca-admin@med.test", UserRole.HOSPITAL_ADMIN);
        donorPharm = saveUser(donorHosp.getId(), "ca-pharm@med.test", UserRole.PHARMACIST);
        receiverPharm = saveUser(receiverHosp.getId(), "cb-pharm@med.test", UserRole.PHARMACIST);

        Medicine m = new Medicine();
        m.setMedicineCode("MED-CONC-TR");
        m.setGenericName("Ceftriaxone");
        m.setBrandName("Monocef");
        m.setDosageForm("VIAL");
        m.setStrength("1g");
        m.setUnitOfMeasure("VIALS");
        m.setCategory("Antibiotic");
        m.setStorageType(StorageType.AMBIENT);
        m.setDefaultSafetyStockQty(50);
        m.setMinShelfLifeDays(15);
        med = medicineRepository.save(m);

        LocalDate today = LocalDate.now(clock);
        // Donor holds 150 usable; safety=50 -> max transferable = 100
        donorBatch = new InventoryBatch();
        donorBatch.setHospitalId(donorHosp.getId());
        donorBatch.setMedicineId(med.getId());
        donorBatch.setBatchNumber("B-CONC-TR");
        donorBatch.setSupplierName("Sup");
        donorBatch.setManufacturerName("Mfg");
        donorBatch.setManufactureDate(today.minusMonths(1));
        donorBatch.setExpiryDate(today.plusDays(120));
        donorBatch.setInitialQuantity(150);
        donorBatch.setQuantityOnHand(150);
        donorBatch.setUnitCost(new BigDecimal("25.00"));
        donorBatch.setStatus(BatchStatus.ACTIVE);
        donorBatch = batchRepository.save(donorBatch);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        cleanAll();
    }

    @Test
    void concurrentDispatchesReceiptsAndIdempotentCreatesMaintainExactConsistency() throws Exception {
        // 1. Concurrent Idempotency-Key createTransfer replay (3 threads, same key) -> exactly 1 row created
        runConcurrently(3, idx -> {
            setAuth(receiverPharm);
            return transferService.createTransfer(
                    new TransferDtos.CreateTransferRequest(
                            null, donorHosp.getId(), receiverHosp.getId(), med.getId(),
                            60, null, "Concurrent idempotent create", null
                    ),
                    "shared-create-idem-key"
            );
        });
        assertThat(transferRepository.count()).isEqualTo(1);
        Long t1Id = transferRepository.findAll().get(0).getId();

        // Create second competing APPROVED transfer for 60 (both cannot dispatch safely since 150 - 120 = 30 < 50 safety!)
        setAuth(receiverPharm);
        Long t2Id = transferService.createTransfer(
                new TransferDtos.CreateTransferRequest(
                        null, donorHosp.getId(), receiverHosp.getId(), med.getId(),
                        60, null, "Competing transfer #2", null
                ),
                "second-create-idem-key"
        ).id();

        setAuth(donorAdmin);
        transferService.approveTransfer(t1Id);
        transferService.approveTransfer(t2Id);

        // 2. Concurrent competing dispatches (t1=60 and t2=60) -> only 1 succeeds, other blocked by reserve lock
        var competingResults = runConcurrently(2, idx -> {
            setAuth(donorPharm);
            return transferService.dispatchTransfer(idx == 0 ? t1Id : t2Id, null);
        });
        long dispatchSuccesses = competingResults.stream().filter(Outcome::succeeded).count();
        assertThat(dispatchSuccesses).isEqualTo(1);

        InventoryBatch donorAfterCompeting = batchRepository.findById(donorBatch.getId()).orElseThrow();
        assertThat(donorAfterCompeting.getQuantityOnHand()).isEqualTo(90); // 150 - 60 = 90 >= 50 safety

        Long dispatchedTransferId = competingResults.stream()
                .filter(Outcome::succeeded)
                .map(o -> o.value.id())
                .findFirst().orElseThrow();

        // 3. Concurrent duplicate dispatch on SAME already-dispatched transfer -> all fail (already dispatched)
        var dupDispatches = runConcurrently(3, idx -> {
            setAuth(donorPharm);
            return transferService.dispatchTransfer(dispatchedTransferId, null);
        });
        assertThat(dupDispatches.stream().filter(Outcome::succeeded).count()).isZero();
        assertThat(batchRepository.findById(donorBatch.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(90);

        // 4. Concurrent duplicate receipt on dispatched transfer -> ONLY 1 succeeds; receiver credited strictly +60 once
        var concurrentReceipts = runConcurrently(4, idx -> {
            setAuth(receiverPharm);
            return transferService.receiveTransfer(
                    dispatchedTransferId,
                    new TransferDtos.ReceiveTransferRequest(60, null, null, "Concurrent receipt", null),
                    null
            );
        });
        assertThat(concurrentReceipts.stream().filter(Outcome::succeeded).count()).isEqualTo(1);
        assertThat(concurrentReceipts.stream().filter(o -> !o.succeeded()).count()).isEqualTo(3);

        int receiverTotal = batchRepository.findAll().stream()
                .filter(b -> b.getHospitalId().equals(receiverHosp.getId()))
                .mapToInt(InventoryBatch::getQuantityOnHand)
                .sum();
        assertThat(receiverTotal).isEqualTo(60);
    }

    private <T> List<Outcome<T>> runConcurrently(int threads, IntTask<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Outcome<T>>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            Callable<Outcome<T>> c = () -> {
                ready.countDown();
                go.await(10, TimeUnit.SECONDS);
                try {
                    return new Outcome<>(true, task.run(idx), null);
                } catch (Exception ex) {
                    return new Outcome<>(false, null, ex);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            futures.add(pool.submit(c));
        }

        ready.await(10, TimeUnit.SECONDS);
        go.countDown();

        List<Outcome<T>> outcomes = new ArrayList<>();
        for (Future<Outcome<T>> f : futures) {
            outcomes.add(f.get(15, TimeUnit.SECONDS));
        }
        pool.shutdown();
        return outcomes;
    }

    private void setAuth(User u) {
        MediFlowPrincipal p = new MediFlowPrincipal(u.getId(), u.getEmail(), u.getFullName(), u.getRole(), u.getHospitalId());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.authorities())
        );
    }

    private void cleanAll() {
        receiptRepository.deleteAll();
        allocationRepository.deleteAll();
        transferRepository.deleteAll();
        recommendationRepository.deleteAll();
        forecastRepository.deleteAll();
        policyRepository.deleteAll();
        alertRepository.deleteAll();
        consumptionRepository.deleteAll();
        movementRepository.deleteAll();
        batchRepository.deleteAll();
        medicineRepository.deleteAll();
        userRepository.deleteAll();
        hospitalRepository.deleteAll();
    }

    private Hospital saveHospital(String code, String name, String lat, String lon) {
        Hospital h = new Hospital();
        h.setHospitalCode(code);
        h.setName(name);
        h.setCity("Delhi");
        h.setState("Delhi");
        h.setLatitude(new BigDecimal(lat));
        h.setLongitude(new BigDecimal(lon));
        return hospitalRepository.save(h);
    }

    private User saveUser(Long hospitalId, String email, UserRole role) {
        User u = new User();
        u.setHospitalId(hospitalId);
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("Secret123!"));
        u.setFullName(email);
        u.setRole(role);
        return userRepository.save(u);
    }

    @FunctionalInterface
    interface IntTask<T> {
        T run(int idx) throws Exception;
    }

    record Outcome<T>(boolean succeeded, T value, Exception error) {
        boolean isDomainConflictOrFailure() {
            return !succeeded && error instanceof DomainException;
        }
    }
}
