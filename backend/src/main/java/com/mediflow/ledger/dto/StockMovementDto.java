package com.mediflow.ledger.dto;

import com.mediflow.ledger.domain.MovementType;

import java.time.Instant;

public record StockMovementDto(
        Long id,
        Long hospitalId,
        String hospitalName,
        Long medicineId,
        String medicineCode,
        String medicineName,
        Long batchId,
        String batchNumber,
        MovementType movementType,
        int quantityDelta,
        int balanceAfter,
        String referenceType,
        Long referenceId,
        String referenceCode,
        Long performedBy,
        String performedByName,
        String notes,
        Instant createdAt
) {}
