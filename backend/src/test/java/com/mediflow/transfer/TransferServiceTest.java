package com.mediflow.transfer;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.service.StockLedgerService;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import com.mediflow.support.UnitTestFixtures;
import com.mediflow.transfer.domain.Transfer;
import com.mediflow.transfer.domain.TransferBatchAllocation;
import com.mediflow.transfer.domain.TransferPriority;
import com.mediflow.transfer.domain.TransferReceipt;
import com.mediflow.transfer.domain.TransferStatus;
import com.mediflow.transfer.dto.TransferDtos;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import com.mediflow.transfer.service.TransferQrSigner;
import com.mediflow.transfer.service.TransferService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);

    @Mock private TransferRepository transferRepository;
    @Mock private TransferBatchAllocationRepository allocationRepository;
    @Mock private TransferReceiptRepository receiptRepository;
    @Mock private RedistributionRecommendationRepository recommendationRepository;
    @Mock private HospitalRepository hospitalRepository;
    @Mock private MedicineRepository medicineRepository;
    @Mock private HospitalMedicinePolicyRepository policyRepository;
    @Mock private InventoryBatchRepository batchRepository;
    @Mock private DailyConsumptionRepository consumptionRepository;
    @Mock private UserRepository userRepository;
    @Mock private StockLedgerService ledgerService;
    @Mock private HospitalAccessGuard accessGuard;
    @Mock private PlatformTransactionManager txManager;

    private TransferQrSigner qrSigner;
    private TransferService service;
    private Hospital donor;
    private Hospital receiver;
    private Medicine medicine;

    @BeforeEach
    void setUp() {
        var props = UnitTestFixtures.defaultAppProperties();
        qrSigner = new TransferQrSigner(props, new MockEnvironment());
        lenient().when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

        service = new TransferService(
                transferRepository, allocationRepository, receiptRepository, recommendationRepository,
                hospitalRepository, medicineRepository, policyRepository, batchRepository,
                consumptionRepository, userRepository, ledgerService, qrSigner, accessGuard,
                props, FIXED_CLOCK, txManager
        );

        donor = UnitTestFixtures.hospital(1L, "H-DON", "Donor General", 19.07, 72.87);
        receiver = UnitTestFixtures.hospital(2L, "H-REC", "Receiver Memorial", 19.12, 72.91);
        medicine = UnitTestFixtures.medicine(10L, "MED-10", "Amoxicillin", "CAPSULE", "500mg", 30, 15);

        User uDonorAdmin = new User();
        ReflectionTestUtils.setField(uDonorAdmin, "id", 11L);
        uDonorAdmin.setFullName("Donor Admin");
        User uRecPharm = new User();
        ReflectionTestUtils.setField(uRecPharm, "id", 22L);
        uRecPharm.setFullName("Receiver Pharm");

        lenient().when(hospitalRepository.findAllById(any())).thenReturn(List.of(donor, receiver));
        lenient().when(medicineRepository.findAllById(any())).thenReturn(List.of(medicine));
        lenient().when(userRepository.findAllById(any())).thenReturn(List.of(uDonorAdmin, uRecPharm));
        lenient().when(receiptRepository.findByTransferIdOrderByReceivedAtDescIdDesc(any())).thenReturn(List.of());
        lenient().when(allocationRepository.findByTransferIdOrderByExpiryDateAscIdAsc(any())).thenReturn(List.of());
    }

    @Test
    void approvesDispatchesWithFefoAndHmacQrThenCompletesPartialAndFullReceipts() {
        Transfer t = baseTransfer(100L, TransferStatus.REQUESTED, 40);
        InventoryBatch fefo1 = UnitTestFixtures.batch(
                1001L, 1L, 10L, "DON-B1", TODAY.minusDays(20), TODAY.plusDays(30), 25, BatchStatus.ACTIVE
        );
        InventoryBatch fefo2 = UnitTestFixtures.batch(
                1002L, 1L, 10L, "DON-B2", TODAY.minusDays(10), TODAY.plusDays(90), 80, BatchStatus.ACTIVE
        );

        when(transferRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(t));
        when(transferRepository.saveAndFlush(any(Transfer.class))).thenAnswer(inv -> inv.getArgument(0));
        when(medicineRepository.findById(10L)).thenReturn(Optional.of(medicine));
        when(policyRepository.findByHospitalIdAndMedicineId(1L, 10L)).thenReturn(Optional.empty());
        when(consumptionRepository.findForHospitalMedicineWindow(eq(1L), eq(10L), any(), any())).thenReturn(List.of());
        when(batchRepository.findEligibleBatchesFefoForUpdate(1L, 10L, BatchStatus.ACTIVE, TODAY))
                .thenReturn(List.of(fefo1, fefo2));
        when(transferRepository.findByQrToken(any())).thenReturn(Optional.empty());

        // 1. Donor Hospital Admin approves
        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(11L, UserRole.HOSPITAL_ADMIN, 1L));
        var approved = service.approveTransfer(100L);
        assertThat(approved.status()).isEqualTo(TransferStatus.APPROVED);
        assertThat(t.getQrToken()).startsWith("MFT-");

        // 2. Donor Pharmacist dispatches -> allocates 25 from DON-B1 + 15 from DON-B2, signs QR
        when(batchRepository.findUsableBatchesFefoForUpdate(1L, 10L, BatchStatus.ACTIVE, TODAY))
                .thenReturn(List.of(fefo1, fefo2));
        when(batchRepository.save(any(InventoryBatch.class))).thenAnswer(inv -> inv.getArgument(0));
        when(allocationRepository.save(any(TransferBatchAllocation.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ledgerService.recordMovement(any(), any(), anyInt(), anyInt(), any(), any(), any(), eq(11L), any()))
                .thenReturn(new StockMovement());

        var dispatched = service.dispatchTransfer(100L, "DISP-KEY-1");
        assertThat(dispatched.status()).isEqualTo(TransferStatus.DISPATCHED);
        assertThat(fefo1.getQuantityOnHand()).isZero();
        assertThat(fefo1.getStatus()).isEqualTo(BatchStatus.DEPLETED);
        assertThat(fefo2.getQuantityOnHand()).isEqualTo(65);
        assertThat(qrSigner.verifyConstantTime(t, t.getQrToken(), t.getQrSignature())).isTrue();

        // 3. Invalid HMAC QR signature rejected before stock mutation
        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(22L, UserRole.PHARMACIST, 2L));
        assertThatThrownBy(() -> service.receiveTransfer(
                100L,
                new TransferDtos.ReceiveTransferRequest(10, t.getQrToken(), "tampered-sig", null, "REC-BAD"),
                null
        ))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).getErrorCode())
                .isEqualTo(ErrorCode.QR_SIGNATURE_INVALID);

        // 4. Partial receipt (25 units) followed by remaining receipt (15 units) -> RECEIVED
        TransferBatchAllocation alloc1 = new TransferBatchAllocation();
        alloc1.setTransferId(100L);
        alloc1.setDonorBatchId(1001L);
        alloc1.setBatchNumber("DON-B1");
        alloc1.setSupplierName("S");
        alloc1.setManufacturerName("M");
        alloc1.setManufactureDate(TODAY.minusDays(20));
        alloc1.setExpiryDate(TODAY.plusDays(30));
        alloc1.setUnitCost(fefo1.getUnitCost());
        alloc1.setQuantityAllocated(25);

        TransferBatchAllocation alloc2 = new TransferBatchAllocation();
        alloc2.setTransferId(100L);
        alloc2.setDonorBatchId(1002L);
        alloc2.setBatchNumber("DON-B2");
        alloc2.setSupplierName("S");
        alloc2.setManufacturerName("M");
        alloc2.setManufactureDate(TODAY.minusDays(10));
        alloc2.setExpiryDate(TODAY.plusDays(90));
        alloc2.setUnitCost(fefo2.getUnitCost());
        alloc2.setQuantityAllocated(15);

        when(allocationRepository.findByTransferIdOrderByExpiryDateAscIdAsc(100L)).thenReturn(List.of(alloc1, alloc2));
        when(batchRepository.findByHospitalMedicineAndBatchForUpdate(eq(2L), eq(10L), any())).thenReturn(Optional.empty());
        when(receiptRepository.save(any(TransferReceipt.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ledgerService.recordMovement(any(), eq(MovementType.TRANSFER_RECEIPT_IN), anyInt(), anyInt(), any(), any(), any(), eq(22L), any()))
                .thenReturn(new StockMovement());

        var partial = service.receiveTransfer(
                100L,
                new TransferDtos.ReceiveTransferRequest(25, t.getQrToken(), t.getQrSignature(), "Box 1", "REC-PART-1"),
                null
        );
        assertThat(partial.status()).isEqualTo(TransferStatus.PARTIALLY_RECEIVED);
        assertThat(t.getReceivedQty()).isEqualTo(25);

        var completed = service.receiveTransfer(
                100L,
                new TransferDtos.ReceiveTransferRequest(15, t.getQrToken(), t.getQrSignature(), "Box 2", "REC-PART-2"),
                null
        );
        assertThat(completed.status()).isEqualTo(TransferStatus.RECEIVED);
        assertThat(t.getReceivedQty()).isEqualTo(40);
        verify(receiptRepository, org.mockito.Mockito.times(2)).save(any(TransferReceipt.class));
    }

    @Test
    void enforcesStateTransitionsRejectionsCancellationsAndRoleAuthorization() {
        Transfer requested = baseTransfer(101L, TransferStatus.REQUESTED, 20);
        when(transferRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(requested));

        // Non-donor-admin (receiver admin or network admin) cannot approve
        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(99L, UserRole.NETWORK_ADMIN, null));
        assertThatThrownBy(() -> service.approveTransfer(101L))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).getErrorCode())
                .isEqualTo(ErrorCode.HOSPITAL_ACCESS_DENIED);

        // Cannot dispatch unapproved REQUESTED transfer
        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(11L, UserRole.HOSPITAL_ADMIN, 1L));
        assertThatThrownBy(() -> service.dispatchTransfer(101L, "KEY-UNAPPROVED"))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);

        // Reject valid REQUESTED transfer, then disallow subsequent cancel
        when(transferRepository.saveAndFlush(any(Transfer.class))).thenAnswer(inv -> inv.getArgument(0));
        var rejected = service.rejectTransfer(101L, new TransferDtos.RejectTransferRequest("No reserve"));
        assertThat(rejected.status()).isEqualTo(TransferStatus.REJECTED);

        when(accessGuard.requireHospitalContext()).thenReturn(1L);
        assertThatThrownBy(() -> service.cancelTransfer(101L, new TransferDtos.CancelTransferRequest("Changed mind")))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);

        // Cancel valid APPROVED transfer
        Transfer approved = baseTransfer(102L, TransferStatus.APPROVED, 20);
        when(transferRepository.findByIdForUpdate(102L)).thenReturn(Optional.of(approved));
        var cancelled = service.cancelTransfer(102L, new TransferDtos.CancelTransferRequest("Cancelled"));
        assertThat(cancelled.status()).isEqualTo(TransferStatus.CANCELLED);
    }

    private Transfer baseTransfer(Long id, TransferStatus status, int requestedQty) {
        Transfer t = new Transfer();
        ReflectionTestUtils.setField(t, "id", id);
        t.setTransferNumber("TRF-2026-" + id);
        t.setDonorHospitalId(1L);
        t.setReceiverHospitalId(2L);
        t.setMedicineId(10L);
        t.setRequestedQty(requestedQty);
        t.setStatus(status);
        t.setPriority(TransferPriority.NORMAL);
        t.setRequestedBy(22L);
        return t;
    }
}
