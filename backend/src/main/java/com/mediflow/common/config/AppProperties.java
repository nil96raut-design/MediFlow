package com.mediflow.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "mediflow")
public record AppProperties(
        App app,
        Cors cors,
        Security security,
        Alerts alerts,
        Forecasting forecasting,
        Redistribution redistribution
) {
    public record App(String version, String environment) {}

    public record Cors(List<String> allowedOrigins) {}

    public record Security(String jwtSecret, long jwtExpirationSeconds, String qrHmacSecret) {}

    public record Alerts(
            boolean schedulingEnabled,
            String scheduleCron,
            int expiringSoonDays,
            int stockoutRiskDays,
            double criticalDaysOfCover,
            double criticalStockRatio,
            double lowStockMultiplier,
            int estimationWindowDays
    ) {}

    public record Forecasting(
            String modelVersion,
            int shortWindowDays,
            int longWindowDays,
            double shortWeight,
            double longWeight,
            int defaultLeadTimeDays,
            int defaultHoldoutDays,
            int minBacktestWarmupDays,
            int lowConfidenceActiveDaysThreshold,
            int highConfidenceSpanDaysThreshold
    ) {}

    public record Redistribution(
            int leadTimeDays,
            int safetyStockDays,
            int planningHorizonDays,
            int minTransferShelfLifeDays,
            int nearExpiryRescueDays,
            int recommendationTtlHours
    ) {}
}
