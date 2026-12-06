package com.mediflow.transfer.service;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.HospitalMedicinePolicy;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.config.AppProperties;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.service.WmaForecastCalculator;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.service.StockLedgerService;
import com.mediflow.redistribution.domain.RecommendationStatus;
import com.mediflow.redistribution.domain.RedistributionRecommendation;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import com.mediflow.redistribution.service.RedistributionMatcher;
import com.mediflow.transfer.domain.Transfer;
import com.mediflow.transfer.domain.TransferBatchAllocation;
import com.mediflow.transfer.domain.TransferPriority;
import com.mediflow.transfer.domain.TransferReceipt;
import com.mediflow.transfer.domain.TransferStatus;
import com.mediflow.transfer.dto.TransferDtos;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class TransferService {

    private final TransferRepository transferRepository;
    private final TransferBatchAllocationRepository allocationRepository;
    private final TransferReceiptRepository receiptRepository;
    private final RedistributionRecommendationRepository recommendationRepository;
    private final HospitalRepository hospitalRepository;
    private final MedicineRepository medicineRepository;
    private final HospitalMedicinePolicyRepository policyRepository;
    private final InventoryBatchRepository batchRepository;
    private final DailyConsumptionRepository consumptionRepository;
    private final UserRepository userRepository;
    private final StockLedgerService ledgerService;
    private final TransferQrSigner qrSigner;
    private final HospitalAccessGuard accessGuard;
    private final AppProperties appProperties;
    private final Clock clock;
    private final TransactionTemplate txTemplate;

    public TransferService(
            TransferRepository transferRepository,
            TransferBatchAllocationRepository allocationRepository,
            TransferReceiptRepository receiptRepository,
            RedistributionRecommendationRepository recommendationRepository,
            HospitalRepository hospitalRepository,
            MedicineRepository medicineRepository,
            HospitalMedicinePolicyRepository policyRepository,
            InventoryBatchRepository batchRepository,
            DailyConsumptionRepository consumptionRepository,
            UserRepository userRepository,
            StockLedgerService ledgerService,
            TransferQrSigner qrSigner,
            HospitalAccessGuard accessGuard,
            AppProperties appProperties,
            Clock clock,
            PlatformTransactionManager txManager
    ) {
        this.transferRepository = transferRepository;
        this.allocationRepository = allocationRepository;
        this.receiptRepository = receiptRepository;
        this.recommendationRepository = recommendationRepository;
        this.hospitalRepository = hospitalRepository;
        this.medicineRepository = medicineRepository;
        this.policyRepository = policyRepository;
        this.batchRepository = batchRepository;
        this.consumptionRepository = consumptionRepository;
        this.userRepository = userRepository;
        this.ledgerService = ledgerService;
        this.qrSigner = qrSigner;
        this.accessGuard = accessGuard;
        this.appProperties = appProperties;
        this.clock = clock;
        this.txTemplate = new TransactionTemplate(txManager);
    }

    @Transactional(readOnly = true)
    public List<TransferDtos.TransferResponse> listTransfers(TransferStatus status, String direction) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(null);
        String normalizedDir = direction != null && !direction.isBlank()
                ? direction.trim().toUpperCase()
                : null;
        List<Transfer> transfers = transferRepository.searchTransfers(scopedHospitalId, status, normalizedDir);
        if (transfers.isEmpty()) {
            return List.of();
        }
        return toResponses(transfers);
    }

    @Transactional(readOnly = true)
    public TransferDtos.TransferResponse getTransfer(Long id) {
        Transfer t = transferRepository.findById(id)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Transfer not found."));
        assertParticipantOrNetworkAdmin(t);
        return toResponses(List.of(t)).get(0);
    }

    @Transactional(readOnly = true)
    public TransferDtos.TransferResponse trackByCode(String rawCode) {
        String normalized = TransferQrSigner.normalizeTrackingCode(rawCode);
        if (normalized == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Transfer tracking code is required.");
        }
        Transfer t = transferRepository.findByQrToken(normalized)
                .or(() -> transferRepository.findByTransferNumber(normalized))
                .orElseThrow(() -> new DomainException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "No transfer found matching tracking code: " + normalized
                ));
        assertParticipantOrNetworkAdmin(t);
        return toResponses(List.of(t)).get(0);
    }

    public TransferDtos.TransferResponse createTransfer(
            TransferDtos.CreateTransferRequest request,
            String headerIdempotencyKey
    ) {
        String idempotencyKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (idempotencyKey != null) {
            Transfer existing = transferRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
            if (existing != null) {
                assertParticipantOrNetworkAdmin(existing);
                return toResponses(List.of(existing)).get(0);
            }
        }

        try {
            return txTemplate.execute(status -> doCreateTransfer(request, idempotencyKey));
        } catch (DataIntegrityViolationException ex) {
            if (idempotencyKey != null) {
                Transfer existing = transferRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
                if (existing != null) {
                    assertParticipantOrNetworkAdmin(existing);
                    return toResponses(List.of(existing)).get(0);
                }
            }
            throw new DomainException(
                    ErrorCode.DUPLICATE_TRANSFER_OPERATION,
                    "Duplicate or conflicting transfer creation request detected."
            );
        }
    }

    protected TransferDtos.TransferResponse doCreateTransfer(
            TransferDtos.CreateTransferRequest request,
            String idempotencyKey
    ) {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        if (Objects.equals(request.donorHospitalId(), request.receiverHospitalId())) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Donor and receiver hospitals must be different.");
        }

        if (principal.role() != UserRole.NETWORK_ADMIN) {
            Long callerHosp = accessGuard.requireHospitalContext();
            if (!callerHosp.equals(request.donorHospitalId()) && !callerHosp.equals(request.receiverHospitalId())) {
                throw new DomainException(
                        ErrorCode.HOSPITAL_ACCESS_DENIED,
                        "Hospital-scoped users may only create transfers involving their own hospital."
                );
            }
        }

        Hospital donor = hospitalRepository.findById(request.donorHospitalId())
                .filter(Hospital::isActive)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Active donor hospital not found."));
        Hospital receiver = hospitalRepository.findById(request.receiverHospitalId())
                .filter(Hospital::isActive)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Active receiver hospital not found."));
        Medicine medicine = medicineRepository.findById(request.medicineId())
                .filter(Medicine::isActive)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Active medicine not found."));

        if (request.recommendationId() != null) {
            RedistributionRecommendation rec = recommendationRepository.findByIdForUpdate(request.recommendationId())
                    .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Recommendation not found."));
            if (rec.getStatus() == RecommendationStatus.CONVERTED) {
                throw new DomainException(
                        ErrorCode.DUPLICATE_TRANSFER_OPERATION,
                        "Recommendation has already been converted to a transfer request."
                );
            }
            if (rec.getStatus() != RecommendationStatus.SUGGESTED) {
                throw new DomainException(
                        ErrorCode.INVALID_STATE_TRANSITION,
                        "Recommendation is no longer in SUGGESTED status."
                );
            }
            if (!Objects.equals(rec.getDonorHospitalId(), donor.getId())
                    || !Objects.equals(rec.getReceiverHospitalId(), receiver.getId())
                    || !Objects.equals(rec.getMedicineId(), medicine.getId())) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Transfer hospitals and medicine must match the referenced recommendation."
                );
            }
            rec.setStatus(RecommendationStatus.CONVERTED);
            recommendationRepository.save(rec);
        }

        LocalDate today = LocalDate.now(clock);
        String transferNumber = String.format(
                "TRF-%d-%s",
                today.getYear(),
                UUID.randomUUID().toString().substring(0, 8).toUpperCase()
        );

        Transfer transfer = new Transfer();
        transfer.setTransferNumber(transferNumber);
        transfer.setRecommendationId(request.recommendationId());
        transfer.setDonorHospitalId(donor.getId());
        transfer.setReceiverHospitalId(receiver.getId());
        transfer.setMedicineId(medicine.getId());
        transfer.setRequestedQty(request.requestedQty());
        transfer.setReceivedQty(0);
        transfer.setStatus(TransferStatus.REQUESTED);
        transfer.setPriority(request.priority() != null ? request.priority() : TransferPriority.NORMAL);
        transfer.setReason(request.reason() != null ? request.reason().trim() : null);
        transfer.setIdempotencyKey(idempotencyKey);
        transfer.setRequestedBy(principal.userId());

        Transfer saved = transferRepository.saveAndFlush(transfer);
        return toResponses(List.of(saved)).get(0);
    }

    @Transactional
    public TransferDtos.TransferResponse approveTransfer(Long id) {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        Transfer transfer = transferRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Transfer not found."));

        requireDonorAdmin(principal, transfer);

        if (transfer.getStatus() == TransferStatus.APPROVED) {
            throw new DomainException(ErrorCode.DUPLICATE_TRANSFER_OPERATION, "Transfer is already approved.");
        }
        if (transfer.getStatus() != TransferStatus.REQUESTED) {
            throw new DomainException(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "Only REQUESTED transfers can be approved (current: " + transfer.getStatus() + ")."
            );
        }

        // Validate donor reserve and eligible batch availability WITHOUT deducting stock
        LocalDate today = LocalDate.now(clock);
        Medicine medicine = medicineRepository.findById(transfer.getMedicineId())
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Medicine not found."));
        validateDonorCapacityAndReserve(transfer.getDonorHospitalId(), medicine, transfer.getRequestedQty(), today, false);

        transfer.setStatus(TransferStatus.APPROVED);
        transfer.setApprovedBy(principal.userId());
        transfer.setApprovedAt(clock.instant());
        if (transfer.getQrToken() == null || transfer.getQrToken().isBlank()) {
            String opaqueCode = qrSigner.generateOpaqueTrackingCode();
            while (transferRepository.findByQrToken(opaqueCode).isPresent()) {
                opaqueCode = qrSigner.generateOpaqueTrackingCode();
            }
            transfer.setQrToken(opaqueCode);
        }
        Transfer saved = transferRepository.saveAndFlush(transfer);
        return toResponses(List.of(saved)).get(0);
    }

    @Transactional
    public TransferDtos.TransferResponse rejectTransfer(Long id, TransferDtos.RejectTransferRequest request) {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        Transfer transfer = transferRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Transfer not found."));

        requireDonorAdmin(principal, transfer);

        if (transfer.getStatus() == TransferStatus.REJECTED) {
            throw new DomainException(ErrorCode.DUPLICATE_TRANSFER_OPERATION, "Transfer is already rejected.");
        }
        if (transfer.getStatus() != TransferStatus.REQUESTED) {
            throw new DomainException(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "Only REQUESTED transfers can be rejected (current: " + transfer.getStatus() + ")."
            );
        }

        transfer.setStatus(TransferStatus.REJECTED);
        transfer.setRejectionReason(request.rejectionReason().trim());
        Transfer saved = transferRepository.saveAndFlush(transfer);
        return toResponses(List.of(saved)).get(0);
    }

    @Transactional
    public TransferDtos.TransferResponse cancelTransfer(Long id, TransferDtos.CancelTransferRequest request) {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        Transfer transfer = transferRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Transfer not found."));

        if (principal.role() != UserRole.NETWORK_ADMIN) {
            Long callerHosp = accessGuard.requireHospitalContext();
            boolean participating = callerHosp.equals(transfer.getDonorHospitalId())
                    || callerHosp.equals(transfer.getReceiverHospitalId());
            boolean allowedActor = principal.role() == UserRole.HOSPITAL_ADMIN
                    || principal.userId().equals(transfer.getRequestedBy());
            if (!participating || !allowedActor) {
                throw new DomainException(
                        ErrorCode.HOSPITAL_ACCESS_DENIED,
                        "Only participating Hospital Admins, the original requester, or Network Admin may cancel."
                );
            }
        }

        if (transfer.getStatus() == TransferStatus.CANCELLED) {
            throw new DomainException(ErrorCode.DUPLICATE_TRANSFER_OPERATION, "Transfer is already cancelled.");
        }
        if (transfer.getStatus() != TransferStatus.REQUESTED && transfer.getStatus() != TransferStatus.APPROVED) {
            throw new DomainException(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "Transfer in status " + transfer.getStatus() + " is not eligible for cancellation."
            );
        }

        transfer.setStatus(TransferStatus.CANCELLED);
        transfer.setCancelledBy(principal.userId());
        transfer.setCancelledAt(clock.instant());
        if (request != null && request.reason() != null && !request.reason().isBlank()) {
            transfer.setCancellationReason(request.reason().trim());
        }
        Transfer saved = transferRepository.saveAndFlush(transfer);
        return toResponses(List.of(saved)).get(0);
    }

    @Transactional
    public TransferDtos.TransferResponse dispatchByTrackingCode(String rawCode, String headerIdempotencyKey) {
        String normalized = TransferQrSigner.normalizeTrackingCode(rawCode);
        if (normalized == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Transfer tracking code is required.");
        }
        Transfer found = transferRepository.findByQrToken(normalized)
                .or(() -> transferRepository.findByTransferNumber(normalized))
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Transfer not found for code."));
        return dispatchTransfer(found.getId(), found.getQrToken(), headerIdempotencyKey);
    }

    @Transactional
    public TransferDtos.TransferResponse dispatchTransfer(Long id, String headerIdempotencyKey) {
        return dispatchTransfer(id, null, headerIdempotencyKey);
    }

    @Transactional
    public TransferDtos.TransferResponse dispatchTransfer(
            Long id,
            String expectedTrackingCode,
            String headerIdempotencyKey
    ) {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        String dispatchIdemKey = normalizeKey(headerIdempotencyKey);

        if (dispatchIdemKey != null) {
            Transfer byKey = transferRepository.findByDispatchIdempotencyKey(dispatchIdemKey).orElse(null);
            if (byKey != null) {
                if (!Objects.equals(byKey.getId(), id)) {
                    throw new DomainException(
                            ErrorCode.DUPLICATE_TRANSFER_OPERATION,
                            "Dispatch Idempotency-Key already used on another transfer."
                    );
                }
                assertDonorOperator(principal, byKey);
                return toResponses(List.of(byKey)).get(0);
            }
        }

        Transfer transfer = transferRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Transfer not found."));
        assertDonorOperator(principal, transfer);

        if (dispatchIdemKey != null && Objects.equals(dispatchIdemKey, transfer.getDispatchIdempotencyKey())) {
            return toResponses(List.of(transfer)).get(0);
        }

        if (transfer.getStatus() == TransferStatus.DISPATCHED
                || transfer.getStatus() == TransferStatus.PARTIALLY_RECEIVED
                || transfer.getStatus() == TransferStatus.RECEIVED) {
            throw new DomainException(
                    ErrorCode.DUPLICATE_TRANSFER_OPERATION,
                    "Transfer has already been dispatched."
            );
        }
        if (transfer.getStatus() != TransferStatus.APPROVED) {
            throw new DomainException(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "Only APPROVED transfers can be dispatched (current: " + transfer.getStatus() + ")."
            );
        }

        String providedCode = TransferQrSigner.normalizeTrackingCode(expectedTrackingCode);
        if (providedCode != null) {
            if (transfer.getQrToken() == null || !java.security.MessageDigest.isEqual(
                    transfer.getQrToken().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    providedCode.getBytes(java.nio.charset.StandardCharsets.UTF_8)
            )) {
                throw new DomainException(
                        ErrorCode.QR_SIGNATURE_INVALID,
                        "Dispatch verification code does not match the approved transfer's tracking code."
                );
            }
        }

        LocalDate today = LocalDate.now(clock);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Medicine medicine = medicineRepository.findById(transfer.getMedicineId())
                .filter(Medicine::isActive)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Active medicine not found."));

        List<InventoryBatch> lockedEligible = validateDonorCapacityAndReserve(
                transfer.getDonorHospitalId(), medicine, transfer.getRequestedQty(), today, true
        );

        int remaining = transfer.getRequestedQty();
        for (InventoryBatch batch : lockedEligible) {
            if (remaining <= 0) break;
            int allocQty = Math.min(remaining, batch.getQuantityOnHand());
            if (allocQty <= 0) continue;

            int newBalance = batch.getQuantityOnHand() - allocQty;
            if (newBalance < 0) {
                throw new DomainException(ErrorCode.INSUFFICIENT_USABLE_STOCK, "Negative donor stock prevented.");
            }
            batch.setQuantityOnHand(newBalance);
            if (newBalance == 0) {
                batch.setStatus(BatchStatus.DEPLETED);
            }
            batchRepository.save(batch);

            TransferBatchAllocation alloc = new TransferBatchAllocation();
            alloc.setTransferId(transfer.getId());
            alloc.setDonorBatchId(batch.getId());
            alloc.setBatchNumber(batch.getBatchNumber());
            alloc.setSupplierName(batch.getSupplierName());
            alloc.setManufacturerName(batch.getManufacturerName());
            alloc.setManufactureDate(batch.getManufactureDate());
            alloc.setExpiryDate(batch.getExpiryDate());
            alloc.setUnitCost(batch.getUnitCost());
            alloc.setQuantityAllocated(allocQty);
            alloc.setQuantityReceived(0);
            alloc.setCreatedAt(now);
            allocationRepository.save(alloc);

            ledgerService.recordMovement(
                    batch,
                    MovementType.TRANSFER_DISPATCH_OUT,
                    -allocQty,
                    newBalance,
                    "TRANSFER",
                    transfer.getId(),
                    transfer.getTransferNumber(),
                    principal.userId(),
                    "Transfer dispatch to hospital #" + transfer.getReceiverHospitalId()
            );

            remaining -= allocQty;
        }

        String qrToken = (transfer.getQrToken() != null && !transfer.getQrToken().isBlank())
                ? transfer.getQrToken()
                : qrSigner.generateOpaqueTrackingCode();
        String qrSignature = qrSigner.sign(transfer, qrToken, now);

        transfer.setStatus(TransferStatus.DISPATCHED);
        transfer.setDispatchedQty(transfer.getRequestedQty());
        transfer.setDispatchedBy(principal.userId());
        transfer.setDispatchedAt(now);
        transfer.setDispatchIdempotencyKey(dispatchIdemKey);
        transfer.setQrToken(qrToken);
        transfer.setQrSignature(qrSignature);

        Transfer saved = transferRepository.saveAndFlush(transfer);
        return toResponses(List.of(saved)).get(0);
    }

    public TransferDtos.TransferResponse receiveByTrackingCode(
            String rawCode,
            TransferDtos.ReceiveTransferRequest request,
            String headerIdempotencyKey
    ) {
        String normalized = TransferQrSigner.normalizeTrackingCode(rawCode);
        if (normalized == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Transfer tracking code is required.");
        }
        String idemKey = resolveIdempotencyKey(headerIdempotencyKey, request != null ? request.idempotencyKey() : null);
        if (idemKey != null) {
            TransferReceipt existingReceipt = receiptRepository.findByIdempotencyKey(idemKey).orElse(null);
            if (existingReceipt != null) {
                return getTransfer(existingReceipt.getTransferId());
            }
        }

        try {
            return txTemplate.execute(status -> doReceive(
                    null,
                    null,
                    normalized,
                    request != null ? request.quantityReceived() : null,
                    null,
                    null,
                    request != null ? request.notes() : null,
                    idemKey,
                    true,
                    true
            ));
        } catch (DataIntegrityViolationException ex) {
            if (idemKey != null && receiptRepository.findByIdempotencyKey(idemKey).isPresent()) {
                return getTransfer(receiptRepository.findByIdempotencyKey(idemKey).get().getTransferId());
            }
            throw new DomainException(ErrorCode.DUPLICATE_TRANSFER_OPERATION, "Duplicate receipt verification detected.");
        }
    }

    public TransferDtos.TransferResponse receiveTransfer(
            Long id,
            TransferDtos.ReceiveTransferRequest request,
            String headerIdempotencyKey
    ) {
        String idemKey = resolveIdempotencyKey(headerIdempotencyKey, request != null ? request.idempotencyKey() : null);
        if (idemKey != null) {
            TransferReceipt existingReceipt = receiptRepository.findByIdempotencyKey(idemKey).orElse(null);
            if (existingReceipt != null) {
                if (!Objects.equals(existingReceipt.getTransferId(), id)) {
                    throw new DomainException(
                            ErrorCode.DUPLICATE_TRANSFER_OPERATION,
                            "Receipt Idempotency-Key belongs to another transfer."
                    );
                }
                return getTransfer(id);
            }
        }

        try {
            return txTemplate.execute(status -> doReceive(
                    id,
                    null,
                    null,
                    request != null ? request.quantityReceived() : null,
                    request != null ? request.qrToken() : null,
                    request != null ? request.signature() : null,
                    request != null ? request.notes() : null,
                    idemKey,
                    false,
                    false
            ));
        } catch (DataIntegrityViolationException ex) {
            if (idemKey != null && receiptRepository.findByIdempotencyKey(idemKey).isPresent()) {
                return getTransfer(id);
            }
            throw new DomainException(ErrorCode.DUPLICATE_TRANSFER_OPERATION, "Duplicate receipt request detected.");
        }
    }

    public TransferDtos.TransferResponse verifyQrAndReceive(
            TransferDtos.VerifyQrRequest request,
            String headerIdempotencyKey
    ) {
        String idemKey = resolveIdempotencyKey(headerIdempotencyKey, request.idempotencyKey());
        if (idemKey != null) {
            TransferReceipt existingReceipt = receiptRepository.findByIdempotencyKey(idemKey).orElse(null);
            if (existingReceipt != null) {
                return getTransfer(existingReceipt.getTransferId());
            }
        }

        String normalizedCode = TransferQrSigner.normalizeTrackingCode(request.trackingCode());
        boolean usingOpaqueCodeOnly = normalizedCode != null
                && (request.signature() == null || request.signature().isBlank());
        String trfNum = request.transferNumber() != null ? request.transferNumber().trim() : null;

        if (normalizedCode == null && (trfNum == null || trfNum.isBlank())) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Either trackingCode or transferNumber with qrToken/signature must be provided."
            );
        }

        try {
            return txTemplate.execute(status -> doReceive(
                    null,
                    trfNum,
                    normalizedCode,
                    request.quantityReceived(),
                    normalizedCode != null ? normalizedCode : request.qrToken(),
                    request.signature(),
                    request.notes(),
                    idemKey,
                    true,
                    usingOpaqueCodeOnly
            ));
        } catch (DataIntegrityViolationException ex) {
            if (idemKey != null && receiptRepository.findByIdempotencyKey(idemKey).isPresent()) {
                TransferReceipt existingReceipt = receiptRepository.findByIdempotencyKey(idemKey).get();
                return getTransfer(existingReceipt.getTransferId());
            }
            throw new DomainException(ErrorCode.DUPLICATE_TRANSFER_OPERATION, "Duplicate QR verification detected.");
        }
    }

    protected TransferDtos.TransferResponse doReceive(
            Long transferId,
            String transferNumber,
            String trackingCode,
            Integer requestedQtyReceived,
            String qrToken,
            String qrSignature,
            String notes,
            String idempotencyKey,
            boolean requireQr,
            boolean verifyInternalSignatureForTrackingCode
    ) {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();

        Transfer transfer;
        if (transferId != null) {
            transfer = transferRepository.findByIdForUpdate(transferId)
                    .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Transfer not found."));
        } else if (trackingCode != null && !trackingCode.isBlank()) {
            transfer = transferRepository.findByQrTokenForUpdate(trackingCode)
                    .or(() -> transferRepository.findByTransferNumberForUpdate(trackingCode))
                    .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Transfer not found for code."));
        } else {
            transfer = transferRepository.findByTransferNumberForUpdate(transferNumber)
                    .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Transfer not found."));
        }

        assertReceiverOperator(principal, transfer);

        if (idempotencyKey != null) {
            TransferReceipt replay = receiptRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
            if (replay != null) {
                if (!Objects.equals(replay.getTransferId(), transfer.getId())) {
                    throw new DomainException(
                            ErrorCode.DUPLICATE_TRANSFER_OPERATION,
                            "Receipt Idempotency-Key belongs to another transfer."
                    );
                }
                return toResponses(List.of(transfer)).get(0);
            }
        }

        if (transfer.getStatus() == TransferStatus.RECEIVED) {
            throw new DomainException(
                    requireQr ? ErrorCode.QR_ALREADY_VERIFIED : ErrorCode.DUPLICATE_TRANSFER_OPERATION,
                    "Transfer receipt has already been completed."
            );
        }
        if (transfer.getStatus() != TransferStatus.DISPATCHED
                && transfer.getStatus() != TransferStatus.PARTIALLY_RECEIVED) {
            throw new DomainException(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "Only DISPATCHED or PARTIALLY_RECEIVED transfers can be received (current: " + transfer.getStatus() + ")."
            );
        }

        boolean qrProvided = (qrToken != null && !qrToken.isBlank()) || (qrSignature != null && !qrSignature.isBlank());
        boolean verifiedByQr = false;
        if (verifyInternalSignatureForTrackingCode) {
            if (!qrSigner.verifyConstantTime(transfer, transfer.getQrToken(), transfer.getQrSignature())) {
                throw new DomainException(
                        ErrorCode.QR_SIGNATURE_INVALID,
                        "Transfer has not been cleanly signed and dispatched."
                );
            }
            verifiedByQr = true;
        } else if (requireQr || qrProvided) {
            if (!qrSigner.verifyConstantTime(transfer, qrToken, qrSignature)) {
                throw new DomainException(
                        ErrorCode.QR_SIGNATURE_INVALID,
                        "Invalid QR token or HMAC-SHA256 signature."
                );
            }
            verifiedByQr = true;
        }

        int dispatchedQty = transfer.getDispatchedQty() != null ? transfer.getDispatchedQty() : 0;
        int remainingToReceive = dispatchedQty - transfer.getReceivedQty();
        if (remainingToReceive <= 0) {
            throw new DomainException(ErrorCode.DUPLICATE_TRANSFER_OPERATION, "No remaining units left to receive.");
        }

        int qtyThisReceipt = requestedQtyReceived != null ? requestedQtyReceived : remainingToReceive;
        if (qtyThisReceipt <= 0 || qtyThisReceipt > remainingToReceive) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Receipt quantity (" + qtyThisReceipt + ") must be between 1 and remaining dispatched quantity ("
                            + remainingToReceive + ")."
            );
        }

        LocalDate today = LocalDate.now(clock);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);

        List<TransferBatchAllocation> allocations = allocationRepository.findByTransferIdOrderByExpiryDateAscIdAsc(transfer.getId());
        int unallocatedRemainder = qtyThisReceipt;

        for (TransferBatchAllocation alloc : allocations) {
            if (unallocatedRemainder <= 0) break;
            int allocRemaining = alloc.getQuantityAllocated() - alloc.getQuantityReceived();
            if (allocRemaining <= 0) continue;

            if (!alloc.getExpiryDate().isAfter(today)) {
                throw new DomainException(
                        ErrorCode.EXPIRED_BATCH_PROHIBITED,
                        "Cannot receive expired batch " + alloc.getBatchNumber() + " (expired " + alloc.getExpiryDate() + ")."
                );
            }

            int creditQty = Math.min(unallocatedRemainder, allocRemaining);

            InventoryBatch receiverBatch = batchRepository
                    .findByHospitalMedicineAndBatchForUpdate(
                            transfer.getReceiverHospitalId(), transfer.getMedicineId(), alloc.getBatchNumber()
                    )
                    .map(existing -> {
                        if (existing.getStatus() == BatchStatus.EXPIRED || !existing.getExpiryDate().isAfter(today)) {
                            throw new DomainException(
                                    ErrorCode.EXPIRED_BATCH_PROHIBITED,
                                    "Cannot credit into expired batch at receiver: " + alloc.getBatchNumber()
                            );
                        }
                        existing.setInitialQuantity(existing.getInitialQuantity() + creditQty);
                        existing.setQuantityOnHand(existing.getQuantityOnHand() + creditQty);
                        existing.setStatus(BatchStatus.ACTIVE);
                        return batchRepository.save(existing);
                    })
                    .orElseGet(() -> {
                        InventoryBatch fresh = new InventoryBatch();
                        fresh.setHospitalId(transfer.getReceiverHospitalId());
                        fresh.setMedicineId(transfer.getMedicineId());
                        fresh.setBatchNumber(alloc.getBatchNumber());
                        fresh.setSupplierName(alloc.getSupplierName());
                        fresh.setManufacturerName(alloc.getManufacturerName());
                        fresh.setManufactureDate(alloc.getManufactureDate());
                        fresh.setExpiryDate(alloc.getExpiryDate());
                        fresh.setInitialQuantity(creditQty);
                        fresh.setQuantityOnHand(creditQty);
                        fresh.setUnitCost(alloc.getUnitCost());
                        fresh.setStatus(BatchStatus.ACTIVE);
                        fresh.setReceivedAt(now);
                        return batchRepository.save(fresh);
                    });

            alloc.setQuantityReceived(alloc.getQuantityReceived() + creditQty);
            alloc.setReceiverBatchId(receiverBatch.getId());
            allocationRepository.save(alloc);

            String movementNote = (notes != null && !notes.isBlank())
                    ? notes.trim()
                    : (qtyThisReceipt < remainingToReceive ? "Partial transfer receipt" : "Transfer receipt")
                            + " from hospital #" + transfer.getDonorHospitalId();

            ledgerService.recordMovement(
                    receiverBatch,
                    MovementType.TRANSFER_RECEIPT_IN,
                    creditQty,
                    receiverBatch.getQuantityOnHand(),
                    "TRANSFER",
                    transfer.getId(),
                    transfer.getTransferNumber(),
                    principal.userId(),
                    movementNote
            );

            unallocatedRemainder -= creditQty;
        }

        if (unallocatedRemainder > 0) {
            throw new DomainException(
                    ErrorCode.INTERNAL_ERROR,
                    "Unable to reconcile receipt quantity against allocated dispatch batches."
            );
        }

        TransferReceipt receipt = new TransferReceipt();
        receipt.setTransferId(transfer.getId());
        receipt.setIdempotencyKey(idempotencyKey);
        receipt.setQuantityReceived(qtyThisReceipt);
        receipt.setVerifiedByQr(verifiedByQr);
        receipt.setReceivedBy(principal.userId());
        receipt.setNotes(notes != null && !notes.isBlank() ? notes.trim() : null);
        receipt.setReceivedAt(now);
        receiptRepository.save(receipt);

        int cumulativeReceived = transfer.getReceivedQty() + qtyThisReceipt;
        transfer.setReceivedQty(cumulativeReceived);
        transfer.setReceivedBy(principal.userId());
        if (notes != null && !notes.isBlank()) {
            transfer.setReceiptNotes(notes.trim());
        }

        if (cumulativeReceived >= dispatchedQty) {
            transfer.setStatus(TransferStatus.RECEIVED);
            transfer.setReceivedAt(now);
            if (verifiedByQr) {
                transfer.setQrVerifiedAt(now);
            }
        } else {
            transfer.setStatus(TransferStatus.PARTIALLY_RECEIVED);
        }

        Transfer saved = transferRepository.saveAndFlush(transfer);
        return toResponses(List.of(saved)).get(0);
    }

    private List<InventoryBatch> validateDonorCapacityAndReserve(
            Long donorHospitalId,
            Medicine medicine,
            int requestedQty,
            LocalDate today,
            boolean lockBatches
    ) {
        RedistributionMatcher.Config rCfg = RedistributionMatcher.Config.from(appProperties);
        WmaForecastCalculator.Config fCfg = WmaForecastCalculator.Config.from(appProperties);

        int requiredShelfLife = Math.max(medicine.getMinShelfLifeDays(), rCfg.minTransferShelfLifeDays());
        LocalDate shelfLifeCutoff = today.plusDays(requiredShelfLife);

        List<InventoryBatch> usableBatches = lockBatches
                ? batchRepository.findUsableBatchesFefoForUpdate(donorHospitalId, medicine.getId(), BatchStatus.ACTIVE, today)
                : batchRepository.findEligibleBatchesFefoForUpdate(donorHospitalId, medicine.getId(), BatchStatus.ACTIVE, today);

        int totalUsable = 0;
        int eligibleQty = 0;
        List<InventoryBatch> eligibleBatches = new java.util.ArrayList<>();
        for (InventoryBatch b : usableBatches) {
            if (b.getStatus() != BatchStatus.ACTIVE || b.getQuantityOnHand() <= 0 || !b.getExpiryDate().isAfter(today)) {
                continue;
            }
            totalUsable += b.getQuantityOnHand();
            if (b.getExpiryDate().isAfter(shelfLifeCutoff)) {
                eligibleQty += b.getQuantityOnHand();
                eligibleBatches.add(b);
            }
        }

        if (eligibleQty < requestedQty) {
            throw new DomainException(
                    ErrorCode.INSUFFICIENT_USABLE_STOCK,
                    String.format(
                            "Insufficient eligible stock with >%dd remaining shelf life at donor. Eligible: %d, requested: %d.",
                            requiredShelfLife, eligibleQty, requestedQty
                    )
            );
        }

        HospitalMedicinePolicy policy = policyRepository
                .findByHospitalIdAndMedicineId(donorHospitalId, medicine.getId())
                .orElse(null);
        int minimumStock = policy != null ? policy.getSafetyStockQty() : medicine.getDefaultSafetyStockQty();

        LocalDate lookbackStart = today.minusDays(fCfg.longWindowDays() - 1L);
        Map<LocalDate, Integer> dailyTotals = new HashMap<>();
        for (DailyConsumption dc : consumptionRepository.findForHospitalMedicineWindow(
                donorHospitalId, medicine.getId(), lookbackStart, today
        )) {
            dailyTotals.merge(dc.getConsumptionDate(), dc.getQuantityConsumed(), Integer::sum);
        }
        double avgDaily = WmaForecastCalculator.computeForecast(dailyTotals, today, 0, 0, null, fCfg).rawDailyDemand();
        int protectedStock = RedistributionMatcher.calculateProtectedStock(minimumStock, avgDaily, rCfg);

        int remainingAfterTransfer = totalUsable - requestedQty;
        if (remainingAfterTransfer < protectedStock) {
            throw new DomainException(
                    ErrorCode.SAFETY_STOCK_VIOLATION,
                    String.format(
                            "Transfer of %d units would leave donor with %d units, violating protected reserve of %d (min safety: %d).",
                            requestedQty, remainingAfterTransfer, protectedStock, minimumStock
                    )
            );
        }

        return eligibleBatches;
    }

    private void assertParticipantOrNetworkAdmin(Transfer t) {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        if (principal.role() == UserRole.NETWORK_ADMIN) {
            return;
        }
        Long callerHosp = accessGuard.requireHospitalContext();
        if (!callerHosp.equals(t.getDonorHospitalId()) && !callerHosp.equals(t.getReceiverHospitalId())) {
            throw new DomainException(
                    ErrorCode.HOSPITAL_ACCESS_DENIED,
                    "Transfer belongs to other hospitals."
            );
        }
    }

    private void requireDonorAdmin(MediFlowPrincipal principal, Transfer t) {
        if (principal.role() != UserRole.HOSPITAL_ADMIN
                || !Objects.equals(principal.hospitalId(), t.getDonorHospitalId())) {
            throw new DomainException(
                    ErrorCode.HOSPITAL_ACCESS_DENIED,
                    "Only an authorized Hospital Admin at the donor hospital may approve or reject transfers."
            );
        }
    }

    private void assertDonorOperator(MediFlowPrincipal principal, Transfer t) {
        boolean roleAllowed = principal.role() == UserRole.PHARMACIST || principal.role() == UserRole.HOSPITAL_ADMIN;
        if (!roleAllowed || !Objects.equals(principal.hospitalId(), t.getDonorHospitalId())) {
            throw new DomainException(
                    ErrorCode.HOSPITAL_ACCESS_DENIED,
                    "Only a Pharmacist or Hospital Admin at the donor hospital may dispatch stock."
            );
        }
    }

    private void assertReceiverOperator(MediFlowPrincipal principal, Transfer t) {
        boolean roleAllowed = principal.role() == UserRole.PHARMACIST || principal.role() == UserRole.HOSPITAL_ADMIN;
        if (!roleAllowed || !Objects.equals(principal.hospitalId(), t.getReceiverHospitalId())) {
            throw new DomainException(
                    ErrorCode.HOSPITAL_ACCESS_DENIED,
                    "Only a Pharmacist or Hospital Admin at the destination hospital may record receipt."
            );
        }
    }

    private List<TransferDtos.TransferResponse> toResponses(List<Transfer> transfers) {
        Set<Long> hospIds = new HashSet<>();
        Set<Long> medIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();

        for (Transfer t : transfers) {
            hospIds.add(t.getDonorHospitalId());
            hospIds.add(t.getReceiverHospitalId());
            medIds.add(t.getMedicineId());
            userIds.add(t.getRequestedBy());
            if (t.getApprovedBy() != null) userIds.add(t.getApprovedBy());
            if (t.getDispatchedBy() != null) userIds.add(t.getDispatchedBy());
            if (t.getReceivedBy() != null) userIds.add(t.getReceivedBy());
            if (t.getCancelledBy() != null) userIds.add(t.getCancelledBy());
        }

        Map<Long, Hospital> hospitals = hospitalRepository.findAllById(hospIds).stream()
                .collect(Collectors.toMap(Hospital::getId, Function.identity()));
        Map<Long, Medicine> medicines = medicineRepository.findAllById(medIds).stream()
                .collect(Collectors.toMap(Medicine::getId, Function.identity()));

        Map<Long, List<TransferReceipt>> receiptsByTransfer = new HashMap<>();
        for (Transfer t : transfers) {
            List<TransferReceipt> rList = receiptRepository.findByTransferIdOrderByReceivedAtDescIdDesc(t.getId());
            receiptsByTransfer.put(t.getId(), rList);
            for (TransferReceipt r : rList) {
                userIds.add(r.getReceivedBy());
            }
        }

        Map<Long, User> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        return transfers.stream().map(t -> {
            Hospital donor = hospitals.get(t.getDonorHospitalId());
            Hospital receiver = hospitals.get(t.getReceiverHospitalId());
            Medicine med = medicines.get(t.getMedicineId());

            List<TransferDtos.BatchAllocationDto> allocs = allocationRepository
                    .findByTransferIdOrderByExpiryDateAscIdAsc(t.getId()).stream()
                    .map(a -> new TransferDtos.BatchAllocationDto(
                            a.getId(),
                            a.getDonorBatchId(),
                            a.getReceiverBatchId(),
                            a.getBatchNumber(),
                            a.getExpiryDate(),
                            a.getQuantityAllocated(),
                            a.getQuantityReceived(),
                            a.getQuantityAllocated() - a.getQuantityReceived()
                    ))
                    .toList();

            List<TransferDtos.ReceiptRecordDto> receiptDtos = receiptsByTransfer
                    .getOrDefault(t.getId(), List.of()).stream()
                    .map(r -> new TransferDtos.ReceiptRecordDto(
                            r.getId(),
                            r.getQuantityReceived(),
                            r.isVerifiedByQr(),
                            r.getReceivedBy(),
                            userName(users, r.getReceivedBy()),
                            r.getNotes(),
                            r.getReceivedAt()
                    ))
                    .toList();

            TransferDtos.QrPayloadDto qrPayload = t.getQrToken() != null && !t.getQrToken().isBlank()
                    ? new TransferDtos.QrPayloadDto(
                            t.getQrToken(),
                            "/transfers/track/" + t.getQrToken(),
                            t.getTransferNumber(),
                            t.getQrToken(),
                            t.getQrSignature()
                    )
                    : null;

            int dispatchedQty = t.getDispatchedQty() != null ? t.getDispatchedQty() : 0;
            int remainingQty = t.getDispatchedQty() != null
                    ? Math.max(0, dispatchedQty - t.getReceivedQty())
                    : t.getRequestedQty();

            return new TransferDtos.TransferResponse(
                    t.getId(),
                    t.getTransferNumber(),
                    t.getRecommendationId(),
                    t.getDonorHospitalId(),
                    donor != null ? donor.getName() : "Hospital #" + t.getDonorHospitalId(),
                    t.getReceiverHospitalId(),
                    receiver != null ? receiver.getName() : "Hospital #" + t.getReceiverHospitalId(),
                    t.getMedicineId(),
                    med != null ? med.getMedicineCode() : "-",
                    med != null ? med.getGenericName() + " " + med.getStrength() + " (" + med.getDosageForm() + ")" : "-",
                    med != null ? med.getDosageForm() : "-",
                    med != null ? med.getStrength() : "-",
                    med != null ? med.getUnitOfMeasure() : "UNITS",
                    t.getRequestedQty(),
                    t.getDispatchedQty(),
                    t.getReceivedQty(),
                    remainingQty,
                    t.getStatus(),
                    t.getPriority(),
                    t.getReason(),
                    t.getRejectionReason(),
                    t.getCancellationReason(),
                    t.getReceiptNotes(),
                    userName(users, t.getRequestedBy()),
                    userName(users, t.getApprovedBy()),
                    userName(users, t.getDispatchedBy()),
                    userName(users, t.getReceivedBy()),
                    userName(users, t.getCancelledBy()),
                    t.getApprovedAt(),
                    t.getDispatchedAt(),
                    t.getReceivedAt(),
                    t.getCancelledAt(),
                    t.getQrVerifiedAt(),
                    qrPayload,
                    allocs,
                    receiptDtos,
                    t.getCreatedAt()
            );
        }).toList();
    }

    private static String userName(Map<Long, User> users, Long userId) {
        if (userId == null) return null;
        User u = users.get(userId);
        return u != null ? u.getFullName() : "User #" + userId;
    }

    private static String normalizeKey(String key) {
        return (key != null && !key.isBlank()) ? key.trim() : null;
    }

    private static String resolveIdempotencyKey(String headerKey, String bodyKey) {
        String h = normalizeKey(headerKey);
        return h != null ? h : normalizeKey(bodyKey);
    }
}
