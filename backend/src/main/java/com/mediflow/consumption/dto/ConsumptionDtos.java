package com.mediflow.consumption.dto;

import com.mediflow.inventory.dto.InventoryDtos;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ConsumptionDtos {

    private ConsumptionDtos() {}

    public record RecordConsumptionRequest(
            @NotNull(message = "Medicine ID is required")
            Long medicineId,

            Long batchId,

            LocalDate consumptionDate,

            @Positive(message = "Quantity consumed must be positive")
            int quantityConsumed,

            @Size(max = 100)
            String wardOrDepartment,

            @Size(max = 255)
            String notes
    ) {}

    public record DailyConsumptionResponse(
            Long id,
            Long hospitalId,
            String hospitalName,
            Long medicineId,
            String medicineCode,
            String medicineName,
            String unitOfMeasure,
            LocalDate consumptionDate,
            int quantityConsumed,
            String wardOrDepartment,
            String notes,
            Long recordedBy,
            String recordedByName,
            Instant createdAt
    ) {}

    public record RecordConsumptionResult(
            DailyConsumptionResponse consumption,
            List<InventoryDtos.MovementLine> fefoBatchDeductions
    ) {}
}
