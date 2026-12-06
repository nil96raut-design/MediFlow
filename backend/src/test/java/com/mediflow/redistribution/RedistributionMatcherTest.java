package com.mediflow.redistribution;

import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.redistribution.service.RedistributionMatcher;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RedistributionMatcherTest {

    private static final RedistributionMatcher.Config CFG = new RedistributionMatcher.Config(
            5, 7, 14, 15, 45, 48
    );

    @Test
    void calculatesProtectedStockSurplusDeficitAndEnforcesAllCaps() {
        LocalDate today = LocalDate.of(2026, 12, 5);

        // Protected stock = max(minStock, ceil(avgDaily * (5 + 7)))
        // Destination: min=100, avgDaily=20 -> protected = max(100, 240) = 240; target = max(240, 280) = 280; usable=60 => deficit=220
        // Donor: min=100, avgDaily=10 -> protected = max(100, 120) = 120; usable=260 (1 expired 40 ignored, 260 valid > 15d) => surplus=140
        // Cap = min(donorSurplus=140, destDeficit=220, eligibleBatch=260) = 140
        int protectedDest = RedistributionMatcher.calculateProtectedStock(100, 20.0, CFG);
        int protectedDonor = RedistributionMatcher.calculateProtectedStock(100, 10.0, CFG);
        assertThat(protectedDest).isEqualTo(240);
        assertThat(protectedDonor).isEqualTo(120);

        var dest = new RedistributionMatcher.HospitalInput(1L, "Dest General", 28.6139, 77.2090);
        var donor = new RedistributionMatcher.HospitalInput(2L, "Donor Hub", 28.4595, 77.0266);
        var med = new RedistributionMatcher.MedicineInput(
                10L, "MED-AMOX-500", "Amoxicillin", "CAPSULE", "500mg", "CAPSULES", 100, 15
        );

        var batches = List.of(
                new RedistributionMatcher.BatchInput(1L, 1L, 10L, "B-DST-1", today.plusDays(60), 60, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(2L, 2L, 10L, "B-EXP", today.minusDays(1), 40, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(3L, 2L, 10L, "B-GOOD", today.plusDays(120), 260, BatchStatus.ACTIVE)
        );

        var recs = RedistributionMatcher.generateMatches(
                List.of(dest, donor),
                List.of(med),
                batches,
                Map.of("1:10", 20.0, "2:10", 10.0),
                Map.of(),
                today,
                CFG
        );

        assertThat(recs).hasSize(1);
        var rec = recs.get(0);
        assertThat(rec.donorHospitalId()).isEqualTo(2L);
        assertThat(rec.receiverHospitalId()).isEqualTo(1L);
        assertThat(rec.donorProtectedStock()).isEqualTo(120);
        assertThat(rec.donorSurplus()).isEqualTo(140);
        assertThat(rec.destinationTargetStock()).isEqualTo(280);
        assertThat(rec.destinationDeficit()).isEqualTo(220);
        assertThat(rec.eligibleBatchQty()).isEqualTo(260);
        assertThat(rec.recommendedQty()).isEqualTo(140);
        assertThat(rec.recommendedQty()).isLessThanOrEqualTo(rec.donorSurplus());
        assertThat(rec.recommendedQty()).isLessThanOrEqualTo(rec.destinationDeficit());
        assertThat(rec.recommendedQty()).isLessThanOrEqualTo(rec.eligibleBatchQty());
        assertThat(rec.reasonSummary()).contains("Amoxicillin 500mg (CAPSULE)").contains("protected reserve");
    }

    @Test
    void enforcesShelfLifeFefoPriorityAndUsesHospitalProximityAsTieBreaker() {
        LocalDate today = LocalDate.of(2026, 12, 5);
        var dest = new RedistributionMatcher.HospitalInput(1L, "City General", 28.6139, 77.2090);
        // Far donor vs Near donor with identical surplus, expiry, and safety profile
        var farDonor = new RedistributionMatcher.HospitalInput(2L, "Far Donor", 19.0760, 72.8777);
        var nearDonor = new RedistributionMatcher.HospitalInput(3L, "Near Donor", 28.5355, 77.3910);

        var med = new RedistributionMatcher.MedicineInput(
                10L, "MED-INS", "Insulin Glargine", "VIAL", "100IU/mL", "VIALS", 50, 20
        );

        // Far donor has 1 ineligible short-shelf batch (10d left <= 20d min) + 200 eligible (100d left)
        // Near donor has 200 eligible (100d left) + 200 later (200d left) -> FEFO prioritizes 100d batch & proximity wins!
        var batches = List.of(
                new RedistributionMatcher.BatchInput(1L, 1L, 10L, "DST-LOW", today.plusDays(90), 10, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(2L, 2L, 10L, "FAR-SHORT", today.plusDays(10), 100, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(3L, 2L, 10L, "FAR-GOOD", today.plusDays(100), 200, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(4L, 3L, 10L, "NEAR-FEFO-1", today.plusDays(100), 200, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(5L, 3L, 10L, "NEAR-FEFO-2", today.plusDays(200), 200, BatchStatus.ACTIVE)
        );

        var recs = RedistributionMatcher.generateMatches(
                List.of(dest, farDonor, nearDonor),
                List.of(med),
                batches,
                Map.of("1:10", 10.0),
                Map.of(),
                today,
                CFG
        );

        assertThat(recs).hasSize(1);
        var rec = recs.get(0);
        assertThat(rec.donorHospitalId()).isEqualTo(3L);
        assertThat(rec.fefoBatchSummary()).startsWith("NEAR-FEFO-1");
        assertThat(rec.distanceKm().doubleValue()).isLessThan(30.0);
    }

    @Test
    void enforcesExactMedicineIdentityAndNeverDoubleAllocatesDonorSurplus() {
        LocalDate today = LocalDate.of(2026, 12, 5);
        var dest1 = new RedistributionMatcher.HospitalInput(1L, "Dest One", 28.61, 77.20);
        var dest2 = new RedistributionMatcher.HospitalInput(2L, "Dest Two", 28.62, 77.21);
        var donor = new RedistributionMatcher.HospitalInput(3L, "Donor Hub", 28.50, 77.10);

        // Two distinct strengths of Amoxicillin — must NEVER cross-match!
        var amox500 = new RedistributionMatcher.MedicineInput(
                10L, "MED-AMX-500", "Amoxicillin", "CAPSULE", "500mg", "CAPSULES", 100, 15
        );
        var amox250 = new RedistributionMatcher.MedicineInput(
                11L, "MED-AMX-250", "Amoxicillin", "TABLET", "250mg", "TABLETS", 100, 15
        );

        // Dest1 & Dest2 both lack 500mg Capsules (usable=20 each, deficit=80 each -> total deficit=160);
        // Donor only holds surplus of 110 in 500mg Capsules + surplus of 200 in 250mg Tablets.
        var batches = List.of(
                new RedistributionMatcher.BatchInput(1L, 1L, 10L, "D1", today.plusDays(90), 20, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(2L, 2L, 10L, "D2", today.plusDays(90), 20, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(3L, 3L, 10L, "DON-500", today.plusDays(90), 210, BatchStatus.ACTIVE),
                new RedistributionMatcher.BatchInput(4L, 3L, 11L, "DON-250", today.plusDays(90), 300, BatchStatus.ACTIVE)
        );

        var recs = RedistributionMatcher.generateMatches(
                List.of(dest1, dest2, donor),
                List.of(amox500, amox250),
                batches,
                Map.of(),
                Map.of(),
                today,
                CFG
        );

        // Total recommended across 500mg Capsules must equal Donor's exact 110 surplus (80 + 30), never touching 250mg Tablets!
        assertThat(recs).allMatch(r -> r.medicineId().equals(10L));
        int totalAllocated500 = recs.stream().mapToInt(RedistributionMatcher.CandidateRecommendation::recommendedQty).sum();
        assertThat(totalAllocated500).isEqualTo(110);
    }
}
