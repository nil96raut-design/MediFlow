package com.mediflow.forecasting.dto;

import com.mediflow.forecasting.domain.ForecastConfidence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ForecastDtos {

    private ForecastDtos() {}

    public record ForecastItemResponse(
            Long id,
            Long hospitalId,
            String hospitalName,
            Long medicineId,
            String medicineCode,
            String medicineName,
            String unitOfMeasure,
            String category,
            LocalDate forecastDate,
            BigDecimal avgLast7d,
            BigDecimal avgLast28d,
            BigDecimal avgDailyDemand,
            BigDecimal predicted7dDemand,
            BigDecimal predicted14dDemand,
            int currentUsableStock,
            int safetyStockQty,
            int reorderPointQty,
            int predictedShortageQty,
            BigDecimal daysOfCover,
            ForecastConfidence confidenceLevel,
            int historyDaysCount,
            String confidenceReason,
            String riskLevel,
            String modelVersion,
            Instant calculatedAt
    ) {}

    public record RecalculateSummaryResponse(
            LocalDate forecastDate,
            String modelVersion,
            int pairsEvaluated,
            int unavailableCount,
            int lowConfidenceCount,
            int shortageCount
    ) {}

    public record ForecastTrendPoint(
            LocalDate date,
            String label,
            String kind,
            Integer historicalConsumption,
            BigDecimal predictedConsumption,
            Integer availableStock,
            Integer reorderThreshold
    ) {}

    public record EvaluationPoint(
            LocalDate date,
            int actualConsumption,
            BigDecimal predictedConsumption,
            BigDecimal absoluteError,
            BigDecimal percentageError
    ) {}

    public record HeldOutEvaluationResponse(
            Long hospitalId,
            String hospitalName,
            Long medicineId,
            String medicineCode,
            String medicineName,
            String modelVersion,
            String status,
            int holdoutDaysRequested,
            int evaluatedPointsCount,
            int mapeEvaluatedPointsCount,
            BigDecimal mae,
            BigDecimal mape,
            String note,
            List<EvaluationPoint> points
    ) {}

    public record ForecastTrendAndEvaluationResponse(
            ForecastItemResponse forecast,
            List<ForecastTrendPoint> series,
            HeldOutEvaluationResponse evaluation
    ) {}
}
