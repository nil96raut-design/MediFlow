package com.mediflow.integration;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.inventory.service.InventoryService;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.support.IntegrationTestFixtures;
import com.mediflow.support.MySqlTestcontainerSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryAndLedgerMySqlIT extends MySqlTestcontainerSupport {

    @Autowired private InventoryService inventoryService;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private IntegrationTestFixtures fixtures;

    @Test
    void maintainsStrictInventoryAndLedgerConsistencyAcrossOperations() {
        Hospital h = fixtures.createHospital("INV-H1", "Ledger Hospital", 19.07, 72.87);
        User pharm = fixtures.createUser(h.getId(), "inv-pharm@test.med", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("INV-MED-1", "Insulin", "VIAL", "100IU", 30, 15);
        LocalDate today = LocalDate.now();

        fixtures.authenticate(pharm);
        try {
            inventoryService.recordOpeningStock(new InventoryDtos.OpeningStockRequest(
                    med.getId(), "B-LED-1", "SupA", "MfgA",
                    today.minusDays(20), today.plusDays(40), 50, new BigDecimal("22.00"), "Opening"
            ));
            inventoryService.recordPurchaseReceipt(new InventoryDtos.PurchaseReceiptRequest(
                    med.getId(), "B-LED-2", "SupA", "MfgA",
                    today.minusDays(5), today.plusDays(120), 40, new BigDecimal("23.00"), "PO-22", null
            ));
            inventoryService.recordConsumption(new InventoryDtos.ConsumptionRequest(
                    med.getId(), null, 65, "Emergency", "FEFO consumption"
            ));
        } finally {
            fixtures.clearAuth();
        }

        List<InventoryBatch> batches = batchRepository.findAll();
        assertThat(batches).hasSize(2);
        int totalOnHand = batches.stream().mapToInt(InventoryBatch::getQuantityOnHand).sum();
        assertThat(totalOnHand).isEqualTo(25);

        for (InventoryBatch b : batches) {
            int ledgerSum = movementRepository.findByBatchIdOrderByIdAsc(b.getId()).stream()
                    .mapToInt(StockMovement::getQuantityDelta)
                    .sum();
            assertThat(ledgerSum).isEqualTo(b.getQuantityOnHand());
        }
    }

    @Test
    void preventsNegativeInventoryUnderConcurrentConsumptionWithMySqlRowLocking() throws Exception {
        Hospital h = fixtures.createHospital("CONC-H1", "Locking Hospital", 19.07, 72.87);
        User pharm = fixtures.createUser(h.getId(), "conc-pharm@test.med", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("CONC-MED-1", "Epinephrine", "AMPOULE", "1mg", 20, 15);
        LocalDate today = LocalDate.now();

        InventoryBatch batch = fixtures.seedOpeningBatch(
                h.getId(), med.getId(), "B-LOCK-1", today.minusDays(10), today.plusDays(90), 100, pharm.getId()
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Callable<String> task = () -> {
            fixtures.authenticate(pharm);
            try {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                inventoryService.recordConsumption(new InventoryDtos.ConsumptionRequest(
                        med.getId(), batch.getId(), 70, "OR", "Concurrent draw"
                ));
                return "SUCCESS";
            } catch (DomainException ex) {
                return ex.getErrorCode().name();
            } finally {
                fixtures.clearAuth();
            }
        };

        Future<String> f1 = pool.submit(task);
        Future<String> f2 = pool.submit(task);
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        List<String> outcomes = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
        pool.shutdownNow();

        assertThat(outcomes).containsExactlyInAnyOrder("SUCCESS", ErrorCode.INSUFFICIENT_USABLE_STOCK.name());

        InventoryBatch refreshed = batchRepository.findById(batch.getId()).orElseThrow();
        assertThat(refreshed.getQuantityOnHand()).isEqualTo(30);
        int ledgerSum = movementRepository.findByBatchIdOrderByIdAsc(batch.getId()).stream()
                .mapToInt(StockMovement::getQuantityDelta)
                .sum();
        assertThat(ledgerSum).isEqualTo(30);
    }
}
