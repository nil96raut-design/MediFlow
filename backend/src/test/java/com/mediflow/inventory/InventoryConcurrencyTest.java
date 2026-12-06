package com.mediflow.inventory;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.inventory.service.InventoryService;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.repository.StockMovementRepository;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class InventoryConcurrencyTest {

    @Autowired private InventoryService inventoryService;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private MedicineRepository medicineRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private HospitalRepository hospitalRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private Long hospitalId;
    private Long medicineId;
    private Long userId;
    private Long batchId;

    @BeforeEach
    void setUp() {
        cleanDatabase();

        Hospital h = new Hospital();
        h.setHospitalCode("HOSP-CONC");
        h.setName("Concurrent Hospital");
        h.setCity("Delhi");
        h.setState("Delhi");
        h.setLatitude(new BigDecimal("28.600000"));
        h.setLongitude(new BigDecimal("77.200000"));
        hospitalId = hospitalRepository.save(h).getId();

        User pharm = new User();
        pharm.setHospitalId(hospitalId);
        pharm.setEmail("conc@mediflow.test");
        pharm.setPasswordHash(passwordEncoder.encode("Secret123!"));
        pharm.setFullName("Concurrent Pharmacist");
        pharm.setRole(UserRole.PHARMACIST);
        userId = userRepository.save(pharm).getId();

        Medicine med = new Medicine();
        med.setMedicineCode("MED-CONC-01");
        med.setGenericName("Ceftriaxone");
        med.setBrandName("Monocef");
        med.setDosageForm("VIAL");
        med.setStrength("1g");
        med.setUnitOfMeasure("VIALS");
        med.setCategory("Antibiotic");
        med.setStorageType(StorageType.AMBIENT);
        medicineId = medicineRepository.save(med).getId();

        setSecurityContext();
        var openRes = inventoryService.recordOpeningStock(new InventoryDtos.OpeningStockRequest(
                medicineId, "BATCH-CONC-100", "MedSupply", "Sun Pharma",
                LocalDate.now().minusDays(10), LocalDate.now().plusMonths(6),
                100, new BigDecimal("25.00"), "Concurrency test opening"
        ));
        batchId = openRes.affectedBatches().get(0).batchId();
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        cleanDatabase();
    }

    @Test
    void concurrentConsumptionNeverProducesNegativeInventory() throws Exception {
        int threads = 5;
        int requestQty = 30; // 5 * 30 = 150 > 100 available -> max 3 can succeed
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger rejections = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                setSecurityContext();
                ready.countDown();
                start.await();
                try {
                    inventoryService.recordConsumption(
                            new InventoryDtos.ConsumptionRequest(medicineId, null, requestQty, "ER", "Parallel test")
                    );
                    successes.incrementAndGet();
                } catch (DomainException ex) {
                    rejections.incrementAndGet();
                } finally {
                    SecurityContextHolder.clearContext();
                }
                return null;
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        executor.shutdown();

        assertThat(successes.get()).isEqualTo(3);
        assertThat(rejections.get()).isEqualTo(2);

        InventoryBatch finalBatch = batchRepository.findById(batchId).orElseThrow();
        assertThat(finalBatch.getQuantityOnHand()).isEqualTo(10);

        int ledgerSum = movementRepository.findByBatchIdOrderByIdAsc(batchId)
                .stream().mapToInt(StockMovement::getQuantityDelta).sum();
        assertThat(ledgerSum).isEqualTo(10);
    }

    private void setSecurityContext() {
        MediFlowPrincipal principal = new MediFlowPrincipal(
                userId, "conc@mediflow.test", "Concurrent Pharmacist", UserRole.PHARMACIST, hospitalId
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities())
        );
    }

    private void cleanDatabase() {
        movementRepository.deleteAll();
        batchRepository.deleteAll();
        medicineRepository.deleteAll();
        userRepository.deleteAll();
        hospitalRepository.deleteAll();
    }
}
