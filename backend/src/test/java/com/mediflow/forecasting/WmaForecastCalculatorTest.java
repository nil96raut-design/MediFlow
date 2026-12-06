package com.mediflow.forecasting;

import com.mediflow.forecasting.domain.ForecastConfidence;
import com.mediflow.forecasting.service.WmaForecastCalculator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WmaForecastCalculatorTest {

    private static final WmaForecastCalculator.Config CFG = WmaForecastCalculator.Config.defaults();

    @Test
    void calculatesExactWeightedMovingAverageAndDerivedSupplyMetrics() {
        LocalDate today = LocalDate.of(2026, 12, 5);
        Map<LocalDate, Integer> dailyTotals = new HashMap<>();
        // Days -27 to -7 (21 days) = 10/day; Days -6 to 0 (7 days) = 20/day
        // avgLast7 = 20.00; avgLast28 = (21*10 + 7*20)/28 = 350/28 = 12.50
        // dailyForecast = 0.7 * 20.00 + 0.3 * 12.50 = 14.00 + 3.75 = 17.75
        for (int offset = 27; offset >= 7; offset--) {
            dailyTotals.put(today.minusDays(offset), 10);
        }
        for (int offset = 6; offset >= 0; offset--) {
            dailyTotals.put(today.minusDays(offset), 20);
        }

        WmaForecastCalculator.ForecastResult res = WmaForecastCalculator.computeForecast(
                dailyTotals, today, 100, 50, null, CFG
        );

        assertThat(res.avgLast7d()).isEqualByComparingTo("20.00");
        assertThat(res.avgLast28d()).isEqualByComparingTo("12.50");
        assertThat(res.avgDailyDemand()).isEqualByComparingTo("17.75");
        assertThat(res.predicted7dDemand()).isEqualByComparingTo("124.25");
        assertThat(res.predicted14dDemand()).isEqualByComparingTo("248.50");
        assertThat(res.daysOfCover()).isEqualByComparingTo("5.63");
        // reorderPoint = safety(50) + ceil(5 * 17.75 = 88.75 -> 89) = 139
        assertThat(res.reorderPointQty()).isEqualTo(139);
        // targetStock = max(reorder(139), ceil(248.50)=249) = 249; shortage = 249 - 100 = 149
        assertThat(res.predictedShortageQty()).isEqualTo(149);
        assertThat(res.confidenceLevel()).isEqualTo(ForecastConfidence.HIGH);
        assertThat(res.historyDaysCount()).isEqualTo(28);
        assertThat(res.riskLevel()).isEqualTo("HIGH");

        // Policy reorder override should be honored directly
        WmaForecastCalculator.ForecastResult policyOverride = WmaForecastCalculator.computeForecast(
                dailyTotals, today, 260, 50, 300, CFG
        );
        assertThat(policyOverride.reorderPointQty()).isEqualTo(300);
        assertThat(policyOverride.predictedShortageQty()).isEqualTo(40);
    }

    @Test
    void marksZeroHistoryAsUnavailableAndPreventsDivideByZero() {
        LocalDate today = LocalDate.of(2026, 12, 5);

        WmaForecastCalculator.ForecastResult res = WmaForecastCalculator.computeForecast(
                Map.of(), today, 75, 40, null, CFG
        );

        assertThat(res.confidenceLevel()).isEqualTo(ForecastConfidence.UNAVAILABLE);
        assertThat(res.avgDailyDemand()).isEqualByComparingTo("0.00");
        assertThat(res.predicted7dDemand()).isEqualByComparingTo("0.00");
        assertThat(res.predicted14dDemand()).isEqualByComparingTo("0.00");
        assertThat(res.daysOfCover()).isNull();
        assertThat(res.reorderPointQty()).isEqualTo(40);
        assertThat(res.predictedShortageQty()).isZero();
        assertThat(res.riskLevel()).isEqualTo("NO_DEMAND");
    }

    @Test
    void marksSparseHistoryAsLowConfidence() {
        LocalDate today = LocalDate.of(2026, 12, 5);
        Map<LocalDate, Integer> sparse = Map.of(
                today.minusDays(2), 14,
                today.minusDays(1), 14,
                today, 14
        );

        WmaForecastCalculator.ForecastResult res = WmaForecastCalculator.computeForecast(
                sparse, today, 50, 20, null, CFG
        );

        assertThat(res.confidenceLevel()).isEqualTo(ForecastConfidence.LOW);
        assertThat(res.historyDaysCount()).isEqualTo(3);
        assertThat(res.confidenceReason()).contains("Low confidence");
        // Zero-filled 7d avg = 42/7 = 6.00; 28d avg = 42/28 = 1.50; daily = 0.7*6 + 0.3*1.5 = 4.65
        assertThat(res.avgLast7d()).isEqualByComparingTo("6.00");
        assertThat(res.avgLast28d()).isEqualByComparingTo("1.50");
        assertThat(res.avgDailyDemand()).isEqualByComparingTo("4.65");
    }

    @Test
    void evaluatesLeakFreeWalkForwardMaeAndMapeOnHeldOutData() {
        LocalDate today = LocalDate.of(2026, 12, 5);
        Map<LocalDate, Integer> series = new HashMap<>();
        // Days -34..-3 (32 warm-up days) = steady 20/day;
        // Holdout last 3 days (-2, -1, 0): 20, 25, 20
        // Note: evaluate 3 holdout days:
        // Day -2 (actual=20): train window <= -3 all 20 -> pred = 20.00, absErr = 0.00, pct = 0.00
        // Day -1 (actual=25): train window <= -2 still has 20 on last 7 & 28 -> pred = 20.00, absErr = 5.00, pct = 20.00%
        // Day  0 (actual=20): train window <= -1 has six 20s + one 25 (avg7 = 145/7 = 20.714285..., avg28 = (27*20+25)/28 = 565/28 = 20.178571...)
        //   pred = 0.7*(145/7) + 0.3*(565/28) = 14.5 + 6.0535714 = 20.5535714 -> 20.55
        //   absErr = 0.5535714, pct = 2.767857%
        // Mean MAE = (0 + 5 + 0.5535714)/3 = 1.85119 -> 1.85
        // Mean MAPE = (0 + 20 + 2.767857)/3 = 7.58928 -> 7.59%
        for (int offset = 34; offset >= 0; offset--) {
            series.put(today.minusDays(offset), offset == 1 ? 25 : 20);
        }

        WmaForecastCalculator.BacktestResult eval = WmaForecastCalculator.evaluateWalkForward(
                series, today, 3, CFG
        );

        assertThat(eval.status()).isEqualTo("EVALUATED");
        assertThat(eval.evaluatedPointsCount()).isEqualTo(3);
        assertThat(eval.mapeEvaluatedPointsCount()).isEqualTo(3);
        assertThat(eval.steps().get(0).predictedConsumption()).isEqualByComparingTo("20.00");
        assertThat(eval.steps().get(1).predictedConsumption()).isEqualByComparingTo("20.00");
        assertThat(eval.steps().get(2).predictedConsumption()).isEqualByComparingTo("20.55");
        assertThat(eval.mae()).isEqualByComparingTo("1.85");
        assertThat(eval.mape()).isEqualByComparingTo("7.59");
    }

    @Test
    void returnsInsufficientHistoryAndHandlesZeroActualsInMapeSafely() {
        LocalDate today = LocalDate.of(2026, 12, 5);
        // Only 8 days span (< 14 warm-up + 3 holdout) -> INSUFFICIENT_HISTORY
        Map<LocalDate, Integer> shortSeries = new HashMap<>();
        for (int offset = 7; offset >= 0; offset--) {
            shortSeries.put(today.minusDays(offset), 10);
        }
        WmaForecastCalculator.BacktestResult shortEval = WmaForecastCalculator.evaluateWalkForward(
                shortSeries, today, 5, CFG
        );
        assertThat(shortEval.status()).isEqualTo("INSUFFICIENT_HISTORY");
        assertThat(shortEval.mae()).isNull();
        assertThat(shortEval.mape()).isNull();

        // Warm-up of 20 days with 0 actual consumption during trailing 3 held-out days
        Map<LocalDate, Integer> zeroTail = new HashMap<>();
        for (int offset = 22; offset >= 3; offset--) {
            zeroTail.put(today.minusDays(offset), 10);
        }
        WmaForecastCalculator.BacktestResult zeroTailEval = WmaForecastCalculator.evaluateWalkForward(
                zeroTail, today, 3, CFG
        );
        assertThat(zeroTailEval.status()).isEqualTo("EVALUATED");
        assertThat(zeroTailEval.evaluatedPointsCount()).isEqualTo(3);
        assertThat(zeroTailEval.mapeEvaluatedPointsCount()).isZero();
        assertThat(zeroTailEval.mae()).isGreaterThan(BigDecimal.ZERO);
        assertThat(zeroTailEval.mape()).isNull();
    }
}
