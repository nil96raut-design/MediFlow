package com.mediflow.inventory.dto;

import com.mediflow.inventory.domain.BatchStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class InventoryDtos {

    private InventoryDtos() {}

    public record OpeningStockRequest(
            @NotNull(message = "Medicine ID is required")
            Long medicineId,

            @NotBlank(message = "Batch number is required")
            @Size(max = 64)
            String batchNumber,

            @NotBlank(message = "Supplier name is required")
            @Size(max = 160)
            String supplierName,

            @NotBlank(message = "Manufacturer name is required")
            @Size(max = 160)
            String manufacturerName,

            @NotNull(message = "Manufacture date is required")
            LocalDate manufactureDate,

            @NotNull(message = "Expiry date is required")
            LocalDate expiryDate,

            @Positive(message = "Opening stock quantity must be positive")
            int quantity,

            @NotNull(message = "Unit cost is required")
            @DecimalMin(value = "0.00", message = "Unit cost cannot be negative")
            BigDecimal unitCost,

            @Size(max = 255)
            String notes
    ) {}

    public record PurchaseReceiptRequest(
            @NotNull(message = "Medicine ID is required")
            Long medicineId,

            @NotBlank(message = "Batch number is required")
            @Size(max = 64)
            String batchNumber,

            @NotBlank(message = "Supplier name is required")
            @Size(max = 160)
            String supplierName,

            @NotBlank(message = "Manufacturer name is required")
            @Size(max = 160)
            String manufacturerName,

            @NotNull(message = "Manufacture date is required")
            LocalDate manufactureDate,

            @NotNull(message = "Expiry date is required")
            LocalDate expiryDate,

            @Positive(message = "Purchase receipt quantity must be positive")
            int quantity,

            @NotNull(message = "Unit cost is required")
            @DecimalMin(value = "0.00", message = "Unit cost cannot be negative")
            BigDecimal unitCost,

            @Size(max = 80)
            String referenceCode,

            @Size(max = 255)
            String notes
    ) {}

    public record ConsumptionRequest(
            @NotNull(message = "Medicine ID is required")
            Long medicineId,

            Long batchId,

            @Positive(message = "Consumption quantity must be positive")
            int quantity,

            @Size(max = 80)
            String wardOrDepartment,

            @Size(max = 255)
            String notes
    ) {}

    public record StockAdjustmentRequest(
            @NotNull(message = "Batch ID is required")
            Long batchId,

            @NotNull(message = "Quantity delta is required")
            Integer quantityDelta,

            @NotBlank(message = "Adjustment reason is required")
            @Size(max = 255)
            String reason,

            @Size(max = 80)
            String referenceCode
    ) {}

    public record BatchResponse(
            Long id,
            Long hospitalId,
            String hospitalName,
            Long medicineId,
            String medicineCode,
            String medicineName,
            String brandName,
            String unitOfMeasure,
            String batchNumber,
            String supplierName,
            String manufacturerName,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            long daysRemaining,
            boolean expiringSoon,
            int initialQuantity,
            int quantityOnHand,
            int safetyStockQty,
            BigDecimal unitCost,
            BatchStatus status,
            Instant receivedAt
    ) {}

    public record InventorySummaryResponse(
            Long hospitalId,
            String hospitalName,
            Long medicineId,
            String medicineCode,
            String medicineName,
            String unitOfMeasure,
            int usableStockQty,
            int expiredStockQty,
            int expiringWithin45dQty,
            int activeBatchCount,
            int safetyStockQty,
            String stockHealth
    ) {}

    public record MovementLine(
            Long movementId,
            Long batchId,
            String batchNumber,
            int quantityDelta,
            int balanceAfter
    ) {}

    public record StockOperationResponse(
            String movementType,
            int totalQuantityChanged,
            List<MovementLine> affectedBatches
    ) {}
}
