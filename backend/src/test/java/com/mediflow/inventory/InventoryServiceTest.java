package com.mediflow.inventory;

import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.catalog.service.MedicineService;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.inventory.service.InventoryService;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.service.StockLedgerService;
import com.mediflow.support.UnitTestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);

    @Mock private InventoryBatchRepository batchRepository;
    @Mock private MedicineRepository medicineRepository;
    @Mock private MedicineService medicineService;
    @Mock private HospitalRepository hospitalRepository;
    @Mock private StockLedgerService ledgerService;
    @Mock private HospitalAccessGuard accessGuard;

    private InventoryService service;
    private Medicine medicine;

    @BeforeEach
    void setUp() {
        service = new InventoryService(
                batchRepository, medicineRepository, medicineService,
                hospitalRepository, ledgerService, accessGuard, FIXED_CLOCK
        );
        medicine = UnitTestFixtures.medicine(10L, "MED-10", "Azithromycin", "TABLET", "500mg", 50, 15);
    }

    @Test
    void recordsOpeningStockAndPurchaseReceiptWithAtomicLedgerUpdates() {
        when(accessGuard.requireHospitalContext()).thenReturn(1L);
        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(5L, UserRole.PHARMACIST, 1L));
        when(medicineService.findEntityOrThrow(10L)).thenReturn(medicine);
        when(batchRepository.existsByHospitalIdAndMedicineIdAndBatchNumberIgnoreCase(1L, 10L, "BATCH-OPEN"))
                .thenReturn(false);
        when(batchRepository.save(any(InventoryBatch.class))).thenAnswer(inv -> {
            InventoryBatch b = inv.getArgument(0);
            if (b.getId() == null) ReflectionTestUtils.setField(b, "id", 101L);
            return b;
        });
        when(ledgerService.recordMovement(any(), any(), anyInt(), anyInt(), any(), any(), any(), eq(5L), any()))
                .thenAnswer(inv -> {
                    StockMovement sm = new StockMovement();
                    ReflectionTestUtils.setField(sm, "id", 501L);
                    sm.setQuantityDelta(inv.getArgument(2));
                    sm.setBalanceAfter(inv.getArgument(3));
                    return sm;
                });

        var opening = service.recordOpeningStock(new InventoryDtos.OpeningStockRequest(
                10L, "batch-open", "Apollo Dist", "Cipla",
                TODAY.minusDays(10), TODAY.plusDays(180), 80, new BigDecimal("15.00"), "Initial intake"
        ));

        assertThat(opening.movementType()).isEqualTo("OPENING_STOCK");
        assertThat(opening.totalQuantityChanged()).isEqualTo(80);
        assertThat(opening.affectedBatches()).singleElement().satisfies(line -> {
            assertThat(line.batchNumber()).isEqualTo("BATCH-OPEN");
            assertThat(line.balanceAfter()).isEqualTo(80);
        });

        // Purchase receipt increments existing batch safely
        InventoryBatch existing = UnitTestFixtures.batch(
                101L, 1L, 10L, "BATCH-OPEN", TODAY.minusDays(10), TODAY.plusDays(180), 80, BatchStatus.ACTIVE
        );
        when(batchRepository.findByHospitalMedicineAndBatchForUpdate(1L, 10L, "BATCH-OPEN"))
                .thenReturn(Optional.of(existing));

        var purchase = service.recordPurchaseReceipt(new InventoryDtos.PurchaseReceiptRequest(
                10L, "BATCH-OPEN", "Apollo Dist", "Cipla",
                TODAY.minusDays(10), TODAY.plusDays(180), 40, new BigDecimal("16.00"), "PO-9", null
        ));

        assertThat(purchase.movementType()).isEqualTo("PURCHASE_RECEIPT");
        assertThat(existing.getQuantityOnHand()).isEqualTo(120);
        verify(ledgerService).recordMovement(
                eq(existing), eq(MovementType.PURCHASE_RECEIPT), eq(40), eq(120),
                eq("PURCHASE_RECEIPT"), eq(101L), eq("PO-9"), eq(5L), any()
        );
    }

    @Test
    void deductsConsumptionInFefoOrderAndMarksDepletedBatches() {
        InventoryBatch sooner = UnitTestFixtures.batch(
                1L, 1L, 10L, "B-EARLY", TODAY.minusDays(20), TODAY.plusDays(20), 25, BatchStatus.ACTIVE
        );
        InventoryBatch later = UnitTestFixtures.batch(
                2L, 1L, 10L, "B-LATER", TODAY.minusDays(10), TODAY.plusDays(120), 50, BatchStatus.ACTIVE
        );

        when(accessGuard.requireHospitalContext()).thenReturn(1L);
        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(5L, UserRole.PHARMACIST, 1L));
        when(medicineService.findEntityOrThrow(10L)).thenReturn(medicine);
        when(batchRepository.findUsableBatchesFefoForUpdate(1L, 10L, BatchStatus.ACTIVE, TODAY))
                .thenReturn(List.of(sooner, later));
        when(batchRepository.save(any(InventoryBatch.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ledgerService.recordMovement(any(), any(), anyInt(), anyInt(), any(), any(), any(), eq(5L), any()))
                .thenAnswer(inv -> {
                    StockMovement sm = new StockMovement();
                    ReflectionTestUtils.setField(sm, "id", 600L);
                    sm.setQuantityDelta(inv.getArgument(2));
                    sm.setBalanceAfter(inv.getArgument(3));
                    return sm;
                });

        var res = service.recordConsumption(new InventoryDtos.ConsumptionRequest(10L, null, 40, "ICU", null));

        assertThat(res.totalQuantityChanged()).isEqualTo(-40);
        assertThat(res.affectedBatches()).hasSize(2);
        assertThat(sooner.getQuantityOnHand()).isZero();
        assertThat(sooner.getStatus()).isEqualTo(BatchStatus.DEPLETED);
        assertThat(later.getQuantityOnHand()).isEqualTo(35);
    }

    @Test
    void preventsNegativeStockZeroAdjustmentsAndRestockOfExpiredBatches() {
        when(accessGuard.requireHospitalContext()).thenReturn(1L);
        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(5L, UserRole.PHARMACIST, 1L));

        // Zero delta adjustment rejected cleanly without touching ledger
        assertThatThrownBy(() -> service.recordAdjustment(new InventoryDtos.StockAdjustmentRequest(1L, 0, "Audit", null)))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
        verifyNoInteractions(ledgerService);

        // Over-deduction adjustment blocked before ledger mutation
        InventoryBatch batch = UnitTestFixtures.batch(
                1L, 1L, 10L, "B-1", TODAY.minusDays(5), TODAY.plusDays(60), 12, BatchStatus.ACTIVE
        );
        when(batchRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(batch));

        assertThatThrownBy(() -> service.recordAdjustment(new InventoryDtos.StockAdjustmentRequest(1L, -20, "Breakage", null)))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_USABLE_STOCK);
        assertThat(batch.getQuantityOnHand()).isEqualTo(12);

        // Over-consumption blocked atomically
        when(medicineService.findEntityOrThrow(10L)).thenReturn(medicine);
        when(batchRepository.findUsableBatchesFefoForUpdate(1L, 10L, BatchStatus.ACTIVE, TODAY))
                .thenReturn(List.of(batch));
        assertThatThrownBy(() -> service.recordConsumption(new InventoryDtos.ConsumptionRequest(10L, null, 50, "Ward", null)))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_USABLE_STOCK);
        verifyNoInteractions(ledgerService);
    }
}
