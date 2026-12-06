package com.mediflow.forecasting;

import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.HospitalMedicinePolicy;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.config.AppProperties;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.domain.DemandForecast;
import com.mediflow.forecasting.domain.ForecastConfidence;
import com.mediflow.forecasting.dto.ForecastDtos;
import com.mediflow.forecasting.repository.DemandForecastRepository;
import com.mediflow.forecasting.service.DemandForecastingService;
import com.mediflow.forecasting.service.WmaForecastCalculator;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.support.UnitTestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ForecastingServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);

    @Mock private DemandForecastRepository forecastRepository;
    @Mock private HospitalRepository hospitalRepository;
    @Mock private MedicineRepository medicineRepository;
    @Mock private HospitalMedicinePolicyRepository policyRepository;
    @Mock private InventoryBatchRepository batchRepository;
    @Mock private DailyConsumptionRepository consumptionRepository;
    @Mock private HospitalAccessGuard accessGuard;

    private AppProperties props;
    private DemandForecastingService service;

    @BeforeEach
    void setUp() {
        props = UnitTestFixtures.defaultAppProperties();
        service = new DemandForecastingService(
                forecastRepository,
                hospitalRepository,
                medicineRepository,
                policyRepository,
                batchRepository,
                consumptionRepository,
                accessGuard,
                props,
                FIXED_CLOCK
        );
    }

    @Test
    void computesSevenAndTwentyEightDayWeightedAverageForecastReorderPointAndDaysOfCover() {
        Map<LocalDate, Integer> series = new HashMap<>();
        // Days 0..6 (last 7 days): 20/day; Days 7..27 (prior 21 days): 8/day
        // avg7 = 20.00, avg28 = (7*20 + 21*8)/28 = 11.00
        // weighted = 0.7 * 20 + 0.3 * 11 = 17.30/day -> 7d = 121.10, reorder = 50 + ceil(17.3*5)=137
        for (int i = 0; i < 28; i++) {
            series.put(TODAY.minusDays(i), i < 7 ? 20 : 8);
        }

        WmaForecastCalculator.ForecastResult result = WmaForecastCalculator.computeForecast(
                series, TODAY, 173, 50, null, WmaForecastCalculator.Config.from(props)
        );

        assertThat(result.avgLast7d()).isEqualByComparingTo("20.00");
        assertThat(result.avgLast28d()).isEqualByComparingTo("11.00");
        assertThat(result.avgDailyDemand()).isEqualByComparingTo("17.30");
        assertThat(result.predicted7dDemand()).isEqualByComparingTo("121.10");
        assertThat(result.predicted14dDemand()).isEqualByComparingTo("242.20");
        assertThat(result.reorderPointQty()).isEqualTo(137);
        assertThat(result.daysOfCover()).isEqualByComparingTo("10.00");
        assertThat(result.confidenceLevel()).isEqualTo(ForecastConfidence.HIGH);
        assertThat(result.predictedShortageQty()).isEqualTo(243 - 173); // max(137, ceil(242.20)=243) - 173
    }

    @Test
    void handlesInsufficientHistoryZeroDemandAndNegativeDailyInputsSafely() {
        // Only 3 active days (<7 active threshold and <14 span) -> LOW confidence
        Map<LocalDate, Integer> sparseWithNegative = Map.of(
                TODAY, 14,
                TODAY.minusDays(1), -50, // invalid negative daily input must clamp to 0
                TODAY.minusDays(2), 7
        );
        WmaForecastCalculator.ForecastResult lowConf = WmaForecastCalculator.computeForecast(
                sparseWithNegative, TODAY, 30, 50, null, WmaForecastCalculator.Config.from(props)
        );
        assertThat(lowConf.confidenceLevel()).isEqualTo(ForecastConfidence.LOW);
        assertThat(lowConf.avgLast7d()).isEqualByComparingTo("3.00"); // (14+0+7)/7
        assertThat(lowConf.avgDailyDemand()).isGreaterThan(BigDecimal.ZERO);

        // Zero demand -> UNAVAILABLE confidence, null daysOfCover, NO_DEMAND when well stocked
        WmaForecastCalculator.ForecastResult zeroDemand = WmaForecastCalculator.computeForecast(
                Map.of(TODAY, 0, TODAY.minusDays(3), 0), TODAY, 120, 50, null, WmaForecastCalculator.Config.from(props)
        );
        assertThat(zeroDemand.confidenceLevel()).isEqualTo(ForecastConfidence.UNAVAILABLE);
        assertThat(zeroDemand.avgDailyDemand()).isEqualByComparingTo("0.00");
        assertThat(zeroDemand.predicted7dDemand()).isEqualByComparingTo("0.00");
        assertThat(zeroDemand.daysOfCover()).isNull();
        assertThat(zeroDemand.riskLevel()).isEqualTo("NO_DEMAND");
    }

    @Test
    void persistsForecastVersioningAndPolicyOverridesOnRecalculation() {
        var customProps = new AppProperties(
                props.app(),
                props.cors(),
                props.security(),
                props.alerts(),
                new AppProperties.Forecasting("WMA_7_28_V2", 7, 28, 0.7, 0.3, 5, 7, 14, 7, 28),
                props.redistribution()
        );
        service = new DemandForecastingService(
                forecastRepository, hospitalRepository, medicineRepository, policyRepository,
                batchRepository, consumptionRepository, accessGuard, customProps, FIXED_CLOCK
        );

        Hospital hospital = UnitTestFixtures.hospital(1L, "HOSP-A", "City General", 19.07, 72.87);
        Medicine medicine = UnitTestFixtures.medicine(10L, "MED-1", "Amoxicillin", "CAPSULE", "500mg", 40, 15);
        HospitalMedicinePolicy policy = UnitTestFixtures.policy(1L, 10L, 60, 180);

        when(accessGuard.resolveScopedHospitalId(1L)).thenReturn(1L);
        when(hospitalRepository.findAll()).thenReturn(List.of(hospital));
        when(medicineRepository.findAll()).thenReturn(List.of(medicine));
        when(policyRepository.findAll()).thenReturn(List.of(policy));
        when(batchRepository.findAll()).thenReturn(List.of(
                UnitTestFixtures.batch(100L, 1L, 10L, "B-1", TODAY.minusDays(30), TODAY.plusDays(90), 90, BatchStatus.ACTIVE),
                UnitTestFixtures.batch(101L, 1L, 10L, "B-EXP", TODAY.minusDays(90), TODAY, 200, BatchStatus.ACTIVE)
        ));
        List<DailyConsumption> history = List.of(
                UnitTestFixtures.consumption(1L, 10L, TODAY.minusDays(1), 14),
                UnitTestFixtures.consumption(1L, 10L, TODAY.minusDays(2), 14)
        );
        when(consumptionRepository.searchConsumptions(any(), any(), any(), any())).thenReturn(history);
        when(forecastRepository.findByHospitalIdAndMedicineIdAndForecastDate(1L, 10L, TODAY))
                .thenReturn(Optional.empty());
        when(forecastRepository.save(any(DemandForecast.class))).thenAnswer(inv -> inv.getArgument(0));

        ForecastDtos.RecalculateSummaryResponse summary = service.recalculateForecasts(1L);

        ArgumentCaptor<DemandForecast> captor = ArgumentCaptor.forClass(DemandForecast.class);
        verify(forecastRepository).save(captor.capture());
        DemandForecast saved = captor.getValue();

        assertThat(summary.modelVersion()).isEqualTo("WMA_7_28_V2");
        assertThat(summary.pairsEvaluated()).isEqualTo(1);
        assertThat(summary.shortageCount()).isEqualTo(1);
        assertThat(saved.getModelVersion()).isEqualTo("WMA_7_28_V2");
        assertThat(saved.getCurrentUsableStock()).isEqualTo(90); // expired batch excluded
        assertThat(saved.getSafetyStockQty()).isEqualTo(60);
        assertThat(saved.getReorderPointQty()).isEqualTo(180);
        assertThat(saved.getPredictedShortageQty()).isEqualTo(90); // 180 - 90
    }
}
