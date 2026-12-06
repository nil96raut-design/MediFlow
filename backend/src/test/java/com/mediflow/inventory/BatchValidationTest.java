package com.mediflow.inventory;

import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.catalog.service.MedicineService;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.inventory.service.InventoryService;
import com.mediflow.ledger.service.StockLedgerService;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import com.mediflow.support.UnitTestFixtures;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.transfer.domain.Transfer;
import com.mediflow.transfer.domain.TransferStatus;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import com.mediflow.transfer.service.TransferQrSigner;
import com.mediflow.transfer.service.TransferService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BatchValidationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);
    private static Validator validator;

    @Mock private InventoryBatchRepository batchRepository;
    @Mock private MedicineRepository medicineRepository;
    @Mock private MedicineService medicineService;
    @Mock private HospitalRepository hospitalRepository;
    @Mock private StockLedgerService ledgerService;
    @Mock private HospitalAccessGuard accessGuard;

    @Mock private TransferRepository transferRepository;
    @Mock private TransferBatchAllocationRepository allocationRepository;
    @Mock private TransferReceiptRepository receiptRepository;
    @Mock private RedistributionRecommendationRepository recommendationRepository;
    @Mock private HospitalMedicinePolicyRepository policyRepository;
    @Mock private DailyConsumptionRepository consumptionRepository;
    @Mock private UserRepository userRepository;
    @Mock private PlatformTransactionManager txManager;

    private InventoryService inventoryService;
    private TransferService transferService;
    private Medicine medicine;

    @BeforeAll
    static void initValidator() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @BeforeEach
    void setUp() {
        var props = UnitTestFixtures.defaultAppProperties();
        inventoryService = new InventoryService(
                batchRepository, medicineRepository, medicineService,
                hospitalRepository, ledgerService, accessGuard, FIXED_CLOCK
        );
        transferService = new TransferService(
                transferRepository, allocationRepository, receiptRepository, recommendationRepository,
                hospitalRepository, medicineRepository, policyRepository, batchRepository,
                consumptionRepository, userRepository, ledgerService,
                new TransferQrSigner(props, new MockEnvironment()), accessGuard, props, FIXED_CLOCK, txManager
        );
        medicine = UnitTestFixtures.medicine(10L, "MED-10", "Paracetamol", "TABLET", "650mg", 20, 30);
    }

    @Test
    void enforcesBeanValidationOnMissingManufacturerDatesAndInvalidQuantities() {
        var invalidDto = new InventoryDtos.OpeningStockRequest(
                10L, "   ", "MedSupply", "", // blank batchNumber & manufacturerName
                null, null, 0, new BigDecimal("-1.00"), null
        );
        Set<ConstraintViolation<InventoryDtos.OpeningStockRequest>> violations = validator.validate(invalidDto);
        assertThat(violations)
                .extracting(v -> v.getPropertyPath().toString())
                .contains("batchNumber", "manufacturerName", "manufactureDate", "expiryDate", "quantity", "unitCost");
    }

    @Test
    void rejectsFutureManufactureDateInvertedDatesExpiredIntakeAndDuplicateBatchIdentity() {
        when(accessGuard.requireHospitalContext()).thenReturn(1L);
        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(5L, UserRole.PHARMACIST, 1L));

        assertThatThrownBy(() -> inventoryService.recordOpeningStock(new InventoryDtos.OpeningStockRequest(
                10L, "B-FUT", "Sup", "Mfg", TODAY.plusDays(1), TODAY.plusDays(60), 10, BigDecimal.ONE, null)))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_BATCH_DATES);

        assertThatThrownBy(() -> inventoryService.recordOpeningStock(new InventoryDtos.OpeningStockRequest(
                10L, "B-INV", "Sup", "Mfg", TODAY.minusDays(5), TODAY.minusDays(10), 10, BigDecimal.ONE, null)))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_BATCH_DATES);

        assertThatThrownBy(() -> inventoryService.recordPurchaseReceipt(new InventoryDtos.PurchaseReceiptRequest(
                10L, "B-EXP", "Sup", "Mfg", TODAY.minusDays(30), TODAY, 10, BigDecimal.ONE, null, null)))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getErrorCode())
                .isEqualTo(ErrorCode.EXPIRED_BATCH_PROHIBITED);

        when(medicineService.findEntityOrThrow(10L)).thenReturn(medicine);
        when(batchRepository.existsByHospitalIdAndMedicineIdAndBatchNumberIgnoreCase(1L, 10L, "B-DUP"))
                .thenReturn(true);
        assertThatThrownBy(() -> inventoryService.recordOpeningStock(new InventoryDtos.OpeningStockRequest(
                10L, "b-dup", "Sup", "Mfg", TODAY.minusDays(5), TODAY.plusDays(60), 10, BigDecimal.ONE, null)))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getErrorCode())
                .isEqualTo(ErrorCode.DUPLICATE_RESOURCE);
    }

    @Test
    void enforcesMedicineMinimumRemainingShelfLifeConstraintOnTransferApproval() {
        Transfer t = new Transfer();
        ReflectionTestUtils.setField(t, "id", 55L);
        t.setDonorHospitalId(1L);
        t.setReceiverHospitalId(2L);
        t.setMedicineId(10L);
        t.setRequestedQty(20);
        t.setStatus(TransferStatus.REQUESTED);

        // Medicine requires minShelfLifeDays=30; donor only has a batch expiring in 20 days
        InventoryBatch shortShelfLife = UnitTestFixtures.batch(
                200L, 1L, 10L, "B-SHORT", TODAY.minusDays(30), TODAY.plusDays(20), 100, BatchStatus.ACTIVE
        );

        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(11L, UserRole.HOSPITAL_ADMIN, 1L));
        when(transferRepository.findByIdForUpdate(55L)).thenReturn(Optional.of(t));
        when(medicineRepository.findById(10L)).thenReturn(Optional.of(medicine));
        when(batchRepository.findEligibleBatchesFefoForUpdate(1L, 10L, BatchStatus.ACTIVE, TODAY))
                .thenReturn(List.of(shortShelfLife));

        assertThatThrownBy(() -> transferService.approveTransfer(55L))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_USABLE_STOCK);
    }
}
