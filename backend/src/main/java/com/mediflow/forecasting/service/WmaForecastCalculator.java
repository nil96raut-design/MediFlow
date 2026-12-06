package com.mediflow.forecasting.service;

import com.mediflow.common.config.AppProperties;
import com.mediflow.forecasting.domain.ForecastConfidence;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pure deterministic Weighted Moving Average (WMA_7_28_V1) calculator and
 * walk-forward held-out evaluator with zero external dependencies.
 */
public final class WmaForecastCalculator {

    private WmaForecastCalculator() {}

    public record Config(
            String modelVersion,
            int shortWindowDays,
            int longWindowDays,
            double shortWeight,
            double longWeight,
            int leadTimeDays,
            int defaultHoldoutDays,
            int minBacktestWarmupDays,
            int lowConfidenceActiveDaysThreshold,
            int highConfidenceSpanDaysThreshold
    ) {
        public static Config defaults() {
            return new Config(
                    "WMA_7_28_V1",
                    7,
                    28,
                    0.7,
                    0.3,
                    5,
                    7,
                    14,
                    7,
                    28
            );
        }

        public static Config from(AppProperties props) {
            AppProperties.Forecasting f = props != null ? props.forecasting() : null;
            if (f == null) {
                return defaults();
            }
            return new Config(
                    f.modelVersion() != null && !f.modelVersion().isBlank() ? f.modelVersion() : "WMA_7_28_V1",
                    Math.max(1, f.shortWindowDays()),
                    Math.max(1, f.longWindowDays()),
                    f.shortWeight(),
                    f.longWeight(),
                    Math.max(0, f.defaultLeadTimeDays()),
                    Math.max(3, f.defaultHoldoutDays()),
                    Math.max(7, f.minBacktestWarmupDays()),
                    Math.max(1, f.lowConfidenceActiveDaysThreshold()),
                    Math.max(7, f.highConfidenceSpanDaysThreshold())
            );
        }
    }

    public record ForecastResult(
            BigDecimal avgLast7d,
            BigDecimal avgLast28d,
            BigDecimal avgDailyDemand,
            BigDecimal predicted7dDemand,
            BigDecimal predicted14dDemand,
            int usableStock,
            int safetyStockQty,
            int reorderPointQty,
            int predictedShortageQty,
            BigDecimal daysOfCover,
            ForecastConfidence confidenceLevel,
            int historyDaysCount,
            String confidenceReason,
            String riskLevel,
            double rawDailyDemand
    ) {}

    public record EvaluationStep(
            LocalDate date,
            int actualConsumption,
            BigDecimal predictedConsumption,
            BigDecimal absoluteError,
            BigDecimal percentageError
    ) {}

    public record BacktestResult(
            String status,
            int holdoutDaysRequested,
            int evaluatedPointsCount,
            int mapeEvaluatedPointsCount,
            BigDecimal mae,
            BigDecimal mape,
            String note,
            List<EvaluationStep> steps
    ) {}

    public static ForecastResult computeForecast(
            Map<LocalDate, Integer> dailyTotals,
            LocalDate asOfDate,
            int usableStock,
            int safetyStockQty,
            Integer policyReorderPointQty,
            Config cfg
    ) {
        WindowStats shortStats = inspectWindow(dailyTotals, asOfDate, cfg.shortWindowDays());
        WindowStats longStats = inspectWindow(dailyTotals, asOfDate, cfg.longWindowDays());

        LocalDate earliest = dailyTotals.keySet().stream()
                .filter(d -> !d.isAfter(asOfDate) && dailyTotals.getOrDefault(d, 0) > 0)
                .min(LocalDate::compareTo)
                .orElse(null);

        int historySpanDays = earliest != null
                ? (int) (ChronoUnit.DAYS.between(earliest, asOfDate) + 1)
                : 0;
        int activeDaysInWindow = longStats.activeDays();

        ForecastConfidence confidence;
        String confidenceReason;
        if (activeDaysInWindow == 0) {
            confidence = ForecastConfidence.UNAVAILABLE;
            confidenceReason = String.format(
                    "No consumption records in trailing %d-day lookback window; forecast marked unavailable.",
                    cfg.longWindowDays()
            );
        } else if (activeDaysInWindow < cfg.lowConfidenceActiveDaysThreshold() || historySpanDays < 14) {
            confidence = ForecastConfidence.LOW;
            confidenceReason = String.format(
                    "Low confidence: only %d active day(s) over %d-day span (< %d-day baseline).",
                    activeDaysInWindow, historySpanDays, cfg.lowConfidenceActiveDaysThreshold()
            );
        } else if (historySpanDays < cfg.highConfidenceSpanDaysThreshold() || activeDaysInWindow < 14) {
            confidence = ForecastConfidence.MEDIUM;
            confidenceReason = String.format(
                    "Medium confidence: %d active day(s) over %d-day span (full %dd span improves stability).",
                    activeDaysInWindow, historySpanDays, cfg.longWindowDays()
            );
        } else {
            confidence = ForecastConfidence.HIGH;
            confidenceReason = String.format(
                    "High confidence: %d active day(s) spanning %dd across the 7d/28d WMA baseline.",
                    activeDaysInWindow, historySpanDays
            );
        }

        double rawDaily = confidence == ForecastConfidence.UNAVAILABLE
                ? 0.0
                : Math.max(0.0, cfg.shortWeight() * shortStats.mean() + cfg.longWeight() * longStats.mean());

        int reorderPointQty = policyReorderPointQty != null
                ? policyReorderPointQty
                : (safetyStockQty + (int) Math.ceil(rawDaily * cfg.leadTimeDays()));

        int targetHorizonStock = Math.max(reorderPointQty, (int) Math.ceil(rawDaily * 14.0));
        int predictedShortageQty = Math.max(0, targetHorizonStock - usableStock);

        BigDecimal daysOfCover = rawDaily > 0.0
                ? round2(usableStock / rawDaily)
                : null;

        String riskLevel = classifyRisk(usableStock, safetyStockQty, reorderPointQty, daysOfCover, confidence);

        return new ForecastResult(
                round2(shortStats.mean()),
                round2(longStats.mean()),
                round2(rawDaily),
                round2(rawDaily * 7.0),
                round2(rawDaily * 14.0),
                usableStock,
                safetyStockQty,
                reorderPointQty,
                predictedShortageQty,
                daysOfCover,
                confidence,
                activeDaysInWindow,
                confidenceReason,
                riskLevel,
                rawDaily
        );
    }

    /**
     * Evaluates deterministic 1-step-ahead WMA accuracy on trailing held-out calendar days
     * strictly after a minimum warm-up history window, preventing future data leakage.
     */
    public static BacktestResult evaluateWalkForward(
            Map<LocalDate, Integer> dailyTotals,
            LocalDate today,
            Integer requestedHoldoutDays,
            Config cfg
    ) {
        int holdoutDays = requestedHoldoutDays != null
                ? Math.max(3, Math.min(28, requestedHoldoutDays))
                : cfg.defaultHoldoutDays();

        LocalDate earliestActive = dailyTotals.entrySet().stream()
                .filter(e -> !e.getKey().isAfter(today) && e.getValue() > 0)
                .map(Map.Entry::getKey)
                .min(LocalDate::compareTo)
                .orElse(null);

        if (earliestActive == null) {
            return new BacktestResult(
                    "INSUFFICIENT_HISTORY",
                    holdoutDays,
                    0,
                    0,
                    null,
                    null,
                    "No consumption history available for held-out accuracy evaluation.",
                    List.of()
            );
        }

        LocalDate firstEligibleTestDate = earliestActive.plusDays(cfg.minBacktestWarmupDays());
        LocalDate desiredStart = today.minusDays(holdoutDays - 1L);
        LocalDate evalStart = desiredStart.isAfter(firstEligibleTestDate) ? desiredStart : firstEligibleTestDate;

        long totalSpanDays = ChronoUnit.DAYS.between(earliestActive, today) + 1;
        long availableHoldoutDays = ChronoUnit.DAYS.between(evalStart, today) + 1;

        if (evalStart.isAfter(today) || availableHoldoutDays < 3) {
            return new BacktestResult(
                    "INSUFFICIENT_HISTORY",
                    holdoutDays,
                    0,
                    0,
                    null,
                    null,
                    String.format(
                            "Insufficient history (%dd span) for walk-forward holdout validation; requires >= %dd warm-up plus >= 3 held-out days.",
                            totalSpanDays, cfg.minBacktestWarmupDays()
                    ),
                    List.of()
            );
        }

        List<EvaluationStep> steps = new ArrayList<>();
        double sumAbsError = 0.0;
        double sumPctError = 0.0;
        int mapeCount = 0;

        for (LocalDate testDate = evalStart; !testDate.isAfter(today); testDate = testDate.plusDays(1)) {
            LocalDate trainCutoff = testDate.minusDays(1);
            WindowStats shortStats = inspectWindow(dailyTotals, trainCutoff, cfg.shortWindowDays());
            WindowStats longStats = inspectWindow(dailyTotals, trainCutoff, cfg.longWindowDays());
            double predicted = Math.max(0.0, cfg.shortWeight() * shortStats.mean() + cfg.longWeight() * longStats.mean());

            int actual = Math.max(0, dailyTotals.getOrDefault(testDate, 0));
            double absErr = Math.abs(actual - predicted);
            sumAbsError += absErr;

            BigDecimal pctErrBd = null;
            if (actual > 0) {
                double pctErr = (absErr / actual) * 100.0;
                sumPctError += pctErr;
                mapeCount++;
                pctErrBd = round2(pctErr);
            }

            steps.add(new EvaluationStep(
                    testDate,
                    actual,
                    round2(predicted),
                    round2(absErr),
                    pctErrBd
            ));
        }

        int n = steps.size();
        BigDecimal mae = round2(sumAbsError / n);
        BigDecimal mape = mapeCount > 0 ? round2(sumPctError / mapeCount) : null;

        String note = mape != null
                ? String.format(
                "Measured via leak-free walk-forward holdout across %d day(s) (%d non-zero days in MAPE denominator, >= %dd warm-up).",
                n, mapeCount, cfg.minBacktestWarmupDays())
                : String.format(
                "Evaluated MAE over %d held-out day(s); MAPE undefined because all held-out days had 0 consumption.",
                n);

        return new BacktestResult(
                "EVALUATED",
                holdoutDays,
                n,
                mapeCount,
                mae,
                mape,
                note,
                steps
        );
    }

    public static String classifyRisk(
            int usableStock,
            int safetyStockQty,
            int reorderPointQty,
            BigDecimal daysOfCover,
            ForecastConfidence confidence
    ) {
        if (usableStock == 0
                || (safetyStockQty > 0 && usableStock <= Math.floor(safetyStockQty * 0.25))
                || (daysOfCover != null && daysOfCover.doubleValue() < 2.0)) {
            return "CRITICAL";
        }
        if (usableStock < safetyStockQty || (daysOfCover != null && daysOfCover.doubleValue() < 7.0)) {
            return "HIGH";
        }
        if ((daysOfCover != null && daysOfCover.doubleValue() < 14.0) || usableStock < reorderPointQty) {
            return "MEDIUM";
        }
        if (confidence == ForecastConfidence.UNAVAILABLE) {
            return "NO_DEMAND";
        }
        return "HEALTHY";
    }

    public static BigDecimal round2(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private record WindowStats(double mean, int activeDays) {}

    private static WindowStats inspectWindow(
            Map<LocalDate, Integer> dailyTotals,
            LocalDate asOfDate,
            int windowDays
    ) {
        long sum = 0L;
        int active = 0;
        LocalDate start = asOfDate.minusDays(windowDays - 1L);
        for (LocalDate d = start; !d.isAfter(asOfDate); d = d.plusDays(1)) {
            int qty = Math.max(0, dailyTotals.getOrDefault(d, 0));
            sum += qty;
            if (qty > 0) {
                active++;
            }
        }
        return new WindowStats(sum / (double) windowDays, active);
    }
}
