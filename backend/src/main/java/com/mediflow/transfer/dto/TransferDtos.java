package com.mediflow.transfer.dto;

import com.mediflow.transfer.domain.TransferPriority;
import com.mediflow.transfer.domain.TransferStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class TransferDtos {

    private TransferDtos() {}

    public record CreateTransferRequest(
            Long recommendationId,

            @NotNull(message = "Donor hospital ID is required")
            Long donorHospitalId,

            @NotNull(message = "Receiver hospital ID is required")
            Long receiverHospitalId,

            @NotNull(message = "Medicine ID is required")
            Long medicineId,

            @Positive(message = "Requested quantity must be positive")
            int requestedQty,

            TransferPriority priority,

            @Size(max = 255)
            String reason,

            @Size(max = 100)
            String idempotencyKey
    ) {}

    public record RejectTransferRequest(
            @NotBlank(message = "Rejection reason is required")
            @Size(max = 255)
            String rejectionReason
    ) {}

    public record CancelTransferRequest(
            @Size(max = 255)
            String reason
    ) {}

    public record ReceiveTransferRequest(
            @Positive(message = "Quantity received must be positive when provided")
            Integer quantityReceived,

            @Size(max = 64)
            String qrToken,

            @Size(max = 128)
            String signature,

            @Size(max = 255)
            String notes,

            @Size(max = 100)
            String idempotencyKey
    ) {}

    public record DispatchTransferRequest(
            @Size(max = 120)
            String trackingCode
    ) {}

    public record VerifyQrRequest(
            String trackingCode,

            String transferNumber,

            String qrToken,

            String signature,

            @Positive(message = "Quantity received must be positive when provided")
            Integer quantityReceived,

            @Size(max = 255)
            String notes,

            @Size(max = 100)
            String idempotencyKey
    ) {}

    public record QrPayloadDto(
            String trackingCode,
            String trackingPath,
            String transferNumber,
            String qrToken,
            String signature
    ) {}

    public record BatchAllocationDto(
            Long id,
            Long donorBatchId,
            Long receiverBatchId,
            String batchNumber,
            LocalDate expiryDate,
            int quantityAllocated,
            int quantityReceived,
            int remainingToReceive
    ) {}

    public record ReceiptRecordDto(
            Long id,
            int quantityReceived,
            boolean verifiedByQr,
            Long receivedBy,
            String receivedByName,
            String notes,
            Instant receivedAt
    ) {}

    public record TransferResponse(
            Long id,
            String transferNumber,
            Long recommendationId,
            Long donorHospitalId,
            String donorHospitalName,
            Long receiverHospitalId,
            String receiverHospitalName,
            Long medicineId,
            String medicineCode,
            String medicineName,
            String dosageForm,
            String strength,
            String unitOfMeasure,
            int requestedQty,
            Integer dispatchedQty,
            int receivedQty,
            int remainingQty,
            TransferStatus status,
            TransferPriority priority,
            String reason,
            String rejectionReason,
            String cancellationReason,
            String receiptNotes,
            String requestedByName,
            String approvedByName,
            String dispatchedByName,
            String receivedByName,
            String cancelledByName,
            Instant approvedAt,
            Instant dispatchedAt,
            Instant receivedAt,
            Instant cancelledAt,
            Instant qrVerifiedAt,
            QrPayloadDto qrPayload,
            List<BatchAllocationDto> allocatedBatches,
            List<ReceiptRecordDto> receipts,
            Instant createdAt
    ) {}
}
