package com.mediflow.analytics.dto;

import java.time.LocalDate;
import java.util.List;

public final class DashboardDtos {

    private DashboardDtos() {}

    public record ActualOverviewMetrics(
            long totalHospitals,
            long totalMedicines,
            long totalAvailableStock,
            long lowStockMedicines,
            long expiringBatches,
            long expiredBatches,
            long openAlerts,
            long pendingTransferRequests,
            boolean transfersModuleActive,
            int expiringThresholdDays
    ) {}

    public record CalculatedEstimates(
            int estimationWindowDays,
            int stockoutRiskThresholdDays,
            double estimatedDailyBurnRate,
            Double estimatedDaysOfCover,
            long stockoutRiskMedicinesCount,
            String methodologyNote
    ) {}

    public record ConsumptionTrendPoint(
            LocalDate date,
            String label,
            int actualConsumedQty,
            double estimatedDailyAverage
    ) {}

    public record StockHealthBucket(
            String bucket,
            long count,
            String kind
    ) {}

    public record HospitalStockPoint(
            Long hospitalId,
            String hospitalName,
            long usableStock,
            long expiringSoonStock,
            long expiredStock,
            long openAlerts
    ) {}

    public record DashboardAnalyticsResponse(
            ActualOverviewMetrics actualMetrics,
            CalculatedEstimates calculatedEstimates,
            List<ConsumptionTrendPoint> consumptionTrend,
            List<StockHealthBucket> stockHealthBreakdown,
            List<HospitalStockPoint> hospitalStockSeries,
            List<String> availableCategories
    ) {}

    public record MovementTypeSummary(
            String movementType,
            long entryCount,
            long netUnits
    ) {}

    public record HospitalTransferVolume(
            Long hospitalId,
            String hospitalName,
            long sentUnits,
            long receivedUnits,
            long nearExpiryRescued
    ) {}

    public record ReportsAnalyticsResponse(
            long totalTransfersCount,
            long completedTransfersCount,
            long inTransitTransfersCount,
            long totalUnitsDispatched,
            long totalUnitsReceived,
            long nearExpiryUnitsRescued,
            long totalStockMovements,
            List<MovementTypeSummary> movementBreakdown,
            List<HospitalTransferVolume> hospitalTransferSummary
    ) {}
}
