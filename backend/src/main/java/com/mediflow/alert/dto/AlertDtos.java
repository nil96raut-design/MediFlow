package com.mediflow.alert.dto;

import com.mediflow.alert.domain.AlertSeverity;
import com.mediflow.alert.domain.AlertStatus;
import com.mediflow.alert.domain.AlertType;

import java.time.Instant;

public final class AlertDtos {

    private AlertDtos() {}

    public record AlertResponse(
            Long id,
            Long hospitalId,
            String hospitalName,
            Long medicineId,
            String medicineCode,
            String medicineName,
            Long batchId,
            String batchNumber,
            AlertType alertType,
            AlertSeverity severity,
            AlertStatus status,
            String title,
            String message,
            boolean calculatedEstimate,
            Instant createdAt,
            Instant updatedAt,
            Instant acknowledgedAt,
            Instant resolvedAt
    ) {}

    public record AlertEvaluationSummary(
            int createdCount,
            int updatedCount,
            int resolvedCount,
            int activeOpenCount
    ) {}
}
