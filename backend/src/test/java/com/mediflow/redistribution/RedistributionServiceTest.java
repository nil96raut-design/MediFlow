package com.mediflow.redistribution;

import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.redistribution.domain.RecommendationStatus;
import com.mediflow.redistribution.domain.RedistributionRecommendation;
import com.mediflow.redistribution.dto.RedistributionDtos;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import com.mediflow.redistribution.service.RedistributionMatcher;
import com.mediflow.redistribution.service.RedistributionService;
import com.mediflow.support.UnitTestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedistributionServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);

    @Mock private RedistributionRecommendationRepository recommendationRepository;
    @Mock private HospitalRepository hospitalRepository;
    @Mock private MedicineRepository medicineRepository;
    @Mock private HospitalMedicinePolicyRepository policyRepository;
    @Mock private InventoryBatchRepository batchRepository;
    @Mock private DailyConsumptionRepository consumptionRepository;
    @Mock private HospitalAccessGuard accessGuard;

    private RedistributionService service;

    @BeforeEach
    void setUp() {
        service = new RedistributionService(
                recommendationRepository,
                hospitalRepository,
                medicineRepository,
                policyRepository,
                batchRepository,
                consumptionRepository,
                accessGuard,
                UnitTestFixtures.defaultAppProperties(),
                FIXED_CLOCK
        );
    }

    @Test
    void enforcesDonorProtectedStockQuantityLimitsExpiredAndShelfLifeConstraints() {
        RedistributionMatcher.Config cfg = RedistributionMatcher.Config.defaults();
        var receiver = new RedistributionMatcher.HospitalInput(1L, "Need Hospital", 19.0760, 72.8777);
        var donor = new RedistributionMatcher.HospitalInput(2L, "Surplus Hospital", 19.1200, 72.9000);
        var med = new RedistributionMatcher.MedicineInput(
                10L, "MED-AMOX", "Amoxicillin", "CAPSULE", "500mg", "UNITS", 50, 15
        );

        // Receiver has usable 20, avgDaily=10 -> safety=ceil(7*10)=70, horizon=140 -> deficit=120
        // Donor has:
        //   - 100 expired (excluded completely)
        //   - 200 expiring in 10d (counts toward usable safety reserve, NOT transferable because <= 15d shelf life!)
        //   - 180 expiring in 60d (transferable!)
        // Donor total usable = 380, avgDaily = 20 -> protected = max(50, ceil(20 * (5 + 7))) = 240 -> surplus = 140, eligible = 180 -> max transfer = 120
        List<RedistributionMatcher.BatchInput> batches = List.of(
                new RedistributionMatcher.BatchInput(1L, 1L, 10L, "REC-1", TODAY.plusDays(90), 20, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(2L, 2L, 10L, "DON-EXP", TODAY, 100, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(3L, 2L, 10L, "DON-SHORT", TODAY.plusDays(10), 200, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(4L, 2L, 10L, "DON-ELIG", TODAY.plusDays(60), 180, BatchStatus.ACTIVE)
        );
        Map<String, Double> demand = Map.of("1:10", 10.0, "2:10", 20.0);

        List<RedistributionMatcher.CandidateRecommendation> recs = RedistributionMatcher.generateMatches(
                List.of(receiver, donor), List.of(med), batches, demand, Map.of(), TODAY, cfg
        );

        assertThat(recs).hasSize(1);
        RedistributionMatcher.CandidateRecommendation r = recs.get(0);
        assertThat(r.donorProtectedStock()).isEqualTo(240);
        assertThat(r.eligibleBatchQty()).isEqualTo(180);
        assertThat(r.destinationDeficit()).isEqualTo(120);
        assertThat(r.recommendedQty()).isEqualTo(120);
        assertThat(r.fefoBatchSummary()).contains("DON-ELIG");
        assertThat(r.fefoBatchSummary()).doesNotContain("DON-SHORT").doesNotContain("DON-EXP");
    }

    @Test
    void breaksEqualUrgencyTiesByProximityAndFefoBatchOrderAndEnforcesMedicineIdentity() {
        RedistributionMatcher.Config cfg = RedistributionMatcher.Config.defaults();
        var receiver = new RedistributionMatcher.HospitalInput(1L, "Mumbai Central", 19.0760, 72.8777);
        var nearDonor = new RedistributionMatcher.HospitalInput(2L, "Near Donor", 19.1000, 72.8900); // ~3km
        var farDonor = new RedistributionMatcher.HospitalInput(3L, "Far Donor", 18.5204, 73.8567); // ~120km
        var amox500 = new RedistributionMatcher.MedicineInput(
                10L, "MED-500", "Amoxicillin", "CAPSULE", "500mg", "UNITS", 20, 15
        );
        var amox250 = new RedistributionMatcher.MedicineInput(
                11L, "MED-250", "Amoxicillin", "CAPSULE", "250mg", "UNITS", 20, 15
        );

        // Near donor has 500mg batches; Far donor ALSO has 500mg batches PLUS 250mg batches.
        // Receiver only needs 500mg (10 units usable vs 20 safety -> deficit 10).
        List<RedistributionMatcher.BatchInput> batches = List.of(
                new RedistributionMatcher.BatchInput(1L, 1L, 10L, "R-500", TODAY.plusDays(120), 10, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(2L, 2L, 10L, "NEAR-LATE", TODAY.plusDays(120), 60, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(3L, 2L, 10L, "NEAR-FEFO", TODAY.plusDays(60), 60, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(4L, 3L, 10L, "FAR-500", TODAY.plusDays(60), 100, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(5L, 3L, 11L, "FAR-250", TODAY.plusDays(60), 500, BatchStatus.ACTIVE)
        );

        List<RedistributionMatcher.CandidateRecommendation> recs = RedistributionMatcher.generateMatches(
                List.of(receiver, nearDonor, farDonor), List.of(amox500, amox250), batches, Map.of(), Map.of(), TODAY, cfg
        );

        assertThat(recs).hasSize(1);
        assertThat(recs.get(0).donorHospitalId()).isEqualTo(2L);
        assertThat(recs.get(0).medicineId()).isEqualTo(10L);
        assertThat(recs.get(0).fefoBatchSummary()).startsWith("NEAR-FEFO");
    }

    @Test
    void servicePersistsScopedRecommendationsAndBlocksUnauthorizedDismissal() {
        Hospital h1 = UnitTestFixtures.hospital(1L, "H-1", "Hospital 1", 19.07, 72.87);
        Hospital h2 = UnitTestFixtures.hospital(2L, "H-2", "Hospital 2", 19.10, 72.89);
        Medicine med = UnitTestFixtures.medicine(10L, "MED-1", "Cefazolin", "VIAL", "1g", 20, 15);

        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(99L, UserRole.NETWORK_ADMIN, null));
        when(hospitalRepository.findAll()).thenReturn(List.of(h1, h2));
        when(medicineRepository.findAll()).thenReturn(List.of(med));
        when(policyRepository.findAll()).thenReturn(List.of());
        when(consumptionRepository.searchConsumptions(any(), any(), any(), any())).thenReturn(List.of());
        when(batchRepository.findAll()).thenReturn(List.of(
                UnitTestFixtures.batch(1L, 1L, 10L, "R-1", TODAY.minusDays(5), TODAY.plusDays(90), 5, BatchStatus.ACTIVE),
                UnitTestFixtures.batch(2L, 2L, 10L, "D-1", TODAY.minusDays(5), TODAY.plusDays(90), 100, BatchStatus.ACTIVE)
        ));
        when(recommendationRepository.findByStatus(RecommendationStatus.SUGGESTED)).thenReturn(List.of());
        when(recommendationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RedistributionDtos.GenerateSummaryResponse summary = service.generateRecommendations();
        assertThat(summary.recommendationsGenerated()).isEqualTo(1);
        verify(recommendationRepository).save(any(RedistributionRecommendation.class));

        // Cross-hospital user cannot dismiss another pair's recommendation
        RedistributionRecommendation existing = new RedistributionRecommendation();
        ReflectionTestUtils.setField(existing, "id", 77L);
        existing.setDonorHospitalId(2L);
        existing.setReceiverHospitalId(1L);
        existing.setStatus(RecommendationStatus.SUGGESTED);

        when(recommendationRepository.findByIdForUpdate(77L)).thenReturn(Optional.of(existing));
        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(30L, UserRole.HOSPITAL_ADMIN, 3L));
        when(accessGuard.requireHospitalContext()).thenReturn(3L);

        assertThatThrownBy(() -> service.dismissRecommendation(77L))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).getErrorCode())
                .isEqualTo(ErrorCode.HOSPITAL_ACCESS_DENIED);
    }
}
