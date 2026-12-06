package com.mediflow.redistribution.service;

import com.mediflow.common.config.AppProperties;
import com.mediflow.inventory.domain.BatchStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Pure deterministic Smart Redistribution Engine matching projected hospital deficits
 * against donor surpluses strictly in read-only memory without mutating inventory.
 */
public final class RedistributionMatcher {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private RedistributionMatcher() {}

    public record Config(
            int leadTimeDays,
            int safetyStockDays,
            int planningHorizonDays,
            int minTransferShelfLifeDays,
            int nearExpiryRescueDays,
            int recommendationTtlHours
    ) {
        public static Config defaults() {
            return new Config(5, 7, 14, 15, 45, 48);
        }

        public static Config from(AppProperties props) {
            AppProperties.Redistribution r = props != null ? props.redistribution() : null;
            if (r == null) {
                return defaults();
            }
            return new Config(
                    Math.max(0, r.leadTimeDays()),
                    Math.max(0, r.safetyStockDays()),
                    Math.max(1, r.planningHorizonDays()),
                    Math.max(0, r.minTransferShelfLifeDays()),
                    Math.max(1, r.nearExpiryRescueDays()),
                    Math.max(1, r.recommendationTtlHours())
            );
        }
    }

    public record HospitalInput(
            Long hospitalId,
            String name,
            double latitude,
            double longitude
    ) {}

    public record MedicineInput(
            Long medicineId,
            String medicineCode,
            String genericName,
            String dosageForm,
            String strength,
            String unitOfMeasure,
            int defaultSafetyStockQty,
            int minShelfLifeDays
    ) {
        public String canonicalIdentity() {
            return (genericName + "|" + dosageForm + "|" + strength + "|" + unitOfMeasure)
                    .trim().toLowerCase(Locale.ROOT);
        }

        public String displayName() {
            return genericName + " " + strength + " (" + dosageForm + ")";
        }
    }

    public record BatchInput(
            Long batchId,
            Long hospitalId,
            Long medicineId,
            String batchNumber,
            LocalDate expiryDate,
            int quantityOnHand,
            BatchStatus status
    ) {}

    public record PairPolicy(
            int safetyStockQty,
            Integer reorderPointQty
    ) {}

    public record CandidateRecommendation(
            Long donorHospitalId,
            Long receiverHospitalId,
            Long medicineId,
            int recommendedQty,
            int donorUsableStock,
            int donorSafetyStock,
            int donorProtectedStock,
            int donorSurplus,
            int eligibleBatchQty,
            int receiverUsableStock,
            int destinationTargetStock,
            int destinationDeficit,
            BigDecimal receiverDaysOfCover,
            BigDecimal distanceKm,
            BigDecimal priorityScore,
            boolean nearExpiryRescue,
            String fefoBatchSummary,
            String reasonSummary
    ) {}

    public static int calculateProtectedStock(
            int minimumStock,
            double avgDailyDemand,
            Config cfg
    ) {
        double bufferDemand = Math.max(0.0, avgDailyDemand) * (cfg.leadTimeDays() + cfg.safetyStockDays());
        return Math.max(minimumStock, (int) Math.ceil(bufferDemand));
    }

    public static List<CandidateRecommendation> generateMatches(
            List<HospitalInput> hospitals,
            List<MedicineInput> medicines,
            List<BatchInput> batches,
            Map<String, Double> avgDailyDemandByPair,
            Map<String, PairPolicy> policyByPair,
            LocalDate today,
            Config cfg
    ) {
        if (hospitals.size() < 2 || medicines.isEmpty()) {
            return List.of();
        }

        Map<Long, HospitalInput> hospitalById = new HashMap<>();
        for (HospitalInput h : hospitals) {
            hospitalById.put(h.hospitalId(), h);
        }

        Map<String, List<BatchInput>> batchesByPair = new HashMap<>();
        for (BatchInput b : batches) {
            batchesByPair.computeIfAbsent(pairKey(b.hospitalId(), b.medicineId()), ignored -> new ArrayList<>()).add(b);
        }

        List<CandidateRecommendation> results = new ArrayList<>();

        for (MedicineInput med : medicines) {
            int requiredShelfLife = Math.max(med.minShelfLifeDays(), cfg.minTransferShelfLifeDays());
            LocalDate shelfLifeCutoff = today.plusDays(requiredShelfLife);
            LocalDate nearExpiryCutoff = today.plusDays(cfg.nearExpiryRescueDays());

            List<ReceiverNeed> receivers = new ArrayList<>();
            List<DonorPool> donors = new ArrayList<>();

            for (HospitalInput h : hospitals) {
                String key = pairKey(h.hospitalId(), med.medicineId());
                double avgDaily = Math.max(0.0, avgDailyDemandByPair.getOrDefault(key, 0.0));
                PairPolicy policy = policyByPair.get(key);
                int minimumStock = policy != null ? policy.safetyStockQty() : med.defaultSafetyStockQty();
                int policyReorder = policy != null && policy.reorderPointQty() != null ? policy.reorderPointQty() : 0;

                int protectedStock = calculateProtectedStock(minimumStock, avgDaily, cfg);
                int horizonDemand = (int) Math.ceil(avgDaily * cfg.planningHorizonDays());
                int targetStock = Math.max(protectedStock, Math.max(policyReorder, horizonDemand));

                List<BatchInput> pairBatches = batchesByPair.getOrDefault(key, List.of());
                boolean hospitalTracksMedicine = !pairBatches.isEmpty() || avgDaily > 0.0 || policy != null;
                if (!hospitalTracksMedicine) {
                    continue;
                }

                int usableStock = 0;
                int eligibleBatchQty = 0;
                List<VirtualBatch> fefoEligible = new ArrayList<>();

                for (BatchInput b : pairBatches) {
                    if (b.status() != BatchStatus.ACTIVE || b.quantityOnHand() <= 0 || !b.expiryDate().isAfter(today)) {
                        continue;
                    }
                    usableStock += b.quantityOnHand();
                    if (b.expiryDate().isAfter(shelfLifeCutoff)) {
                        eligibleBatchQty += b.quantityOnHand();
                        fefoEligible.add(new VirtualBatch(b.batchId(), b.batchNumber(), b.expiryDate(), b.quantityOnHand()));
                    }
                }

                fefoEligible.sort(Comparator.comparing(VirtualBatch::expiryDate).thenComparing(VirtualBatch::batchId));

                int deficit = Math.max(0, targetStock - usableStock);
                int surplus = Math.max(0, usableStock - protectedStock);
                BigDecimal daysOfCover = avgDaily > 0.0 ? round2(usableStock / avgDaily) : null;

                if (deficit > 0 && (usableStock < targetStock)) {
                    int urgencyRank = classifyUrgency(usableStock, minimumStock, daysOfCover);
                    receivers.add(new ReceiverNeed(
                            h, med, usableStock, minimumStock, protectedStock, targetStock,
                            deficit, daysOfCover, urgencyRank, deficit
                    ));
                }

                if (surplus > 0 && eligibleBatchQty > 0) {
                    donors.add(new DonorPool(
                            h, med, usableStock, minimumStock, protectedStock,
                            surplus, eligibleBatchQty, fefoEligible, surplus, eligibleBatchQty
                    ));
                }
            }

            if (receivers.isEmpty() || donors.isEmpty()) {
                continue;
            }

            // Highest urgency and lowest days of cover receive priority
            receivers.sort(Comparator
                    .comparingInt(ReceiverNeed::urgencyRank)
                    .thenComparing(r -> r.daysOfCover != null ? r.daysOfCover : BigDecimal.valueOf(999999))
                    .thenComparing(Comparator.comparingInt(ReceiverNeed::initialDeficit).reversed())
                    .thenComparing(r -> r.hospital.hospitalId()));

            for (ReceiverNeed receiver : receivers) {
                while (receiver.remainingDeficit > 0) {
                    RankedDonor best = selectBestDonor(receiver, donors, today, nearExpiryCutoff);
                    if (best == null) {
                        break;
                    }

                    DonorPool donor = best.donor();
                    int maxTransferable = Math.min(donor.remainingSurplus, donor.remainingEligibleQty);
                    int qty = Math.min(receiver.remainingDeficit, maxTransferable);
                    if (qty <= 0) {
                        break;
                    }

                    // Validate exact medicine identity cleanly before allocating virtually
                    if (!Objects.equals(donor.medicine.medicineId(), receiver.medicine.medicineId())
                            || !Objects.equals(donor.medicine.canonicalIdentity(), receiver.medicine.canonicalIdentity())) {
                        break;
                    }

                    BatchAllocationSummary allocSummary = allocateVirtualFefo(donor.fefoBatches, qty, today, nearExpiryCutoff);
                    if (allocSummary.totalAllocated() <= 0) {
                        break;
                    }

                    int finalQty = allocSummary.totalAllocated();
                    donor.remainingSurplus -= finalQty;
                    donor.remainingEligibleQty -= finalQty;
                    receiver.remainingDeficit -= finalQty;

                    String reason = buildReasonSummary(
                            receiver, donor, finalQty, best.distanceKm(), requiredShelfLife, allocSummary
                    );

                    results.add(new CandidateRecommendation(
                            donor.hospital.hospitalId(),
                            receiver.hospital.hospitalId(),
                            med.medicineId(),
                            finalQty,
                            donor.usableStock,
                            donor.minimumStock,
                            donor.protectedStock,
                            donor.initialSurplus,
                            donor.initialEligibleQty,
                            receiver.usableStock,
                            receiver.targetStock,
                            receiver.initialDeficit,
                            receiver.daysOfCover,
                            round2(best.distanceKm()),
                            round2(best.score()),
                            allocSummary.nearExpiryRescue(),
                            allocSummary.summary(),
                            reason
                    ));
                }
            }
        }

        results.sort(Comparator
                .comparing(CandidateRecommendation::priorityScore, Comparator.reverseOrder())
                .thenComparing(CandidateRecommendation::distanceKm)
                .thenComparing(CandidateRecommendation::receiverHospitalId));

        return results;
    }

    private static RankedDonor selectBestDonor(
            ReceiverNeed receiver,
            List<DonorPool> donors,
            LocalDate today,
            LocalDate nearExpiryCutoff
    ) {
        List<RankedDonor> candidates = new ArrayList<>();
        for (DonorPool d : donors) {
            if (d.hospital.hospitalId().equals(receiver.hospital.hospitalId())) {
                continue;
            }
            int availableFromDonor = Math.min(d.remainingSurplus, d.remainingEligibleQty);
            if (availableFromDonor <= 0) {
                continue;
            }
            LocalDate earliestExpiry = d.fefoBatches.stream()
                    .filter(b -> b.remainingQty > 0)
                    .map(VirtualBatch::expiryDate)
                    .findFirst()
                    .orElse(null);
            if (earliestExpiry == null) {
                continue;
            }

            double distanceKm = haversineKm(
                    d.hospital.latitude(), d.hospital.longitude(),
                    receiver.hospital.latitude(), receiver.hospital.longitude()
            );

            double urgencyScore = receiver.urgencyRank == 0 ? 100.0 : receiver.urgencyRank == 1 ? 75.0 : 45.0;
            double proximityScore = Math.max(0.0, 100.0 - distanceKm * 0.5);
            boolean hasNearExpiry = !earliestExpiry.isAfter(nearExpiryCutoff);
            long daysLeft = Math.max(0L, ChronoUnit.DAYS.between(today, earliestExpiry));
            double fefoScore = hasNearExpiry ? 100.0 : Math.max(10.0, 60.0 - (daysLeft / 10.0));
            double surplusFitScore = Math.min(100.0, 100.0 * availableFromDonor / Math.max(1, receiver.remainingDeficit));

            double totalScore = 0.40 * urgencyScore
                    + 0.25 * proximityScore
                    + 0.20 * fefoScore
                    + 0.15 * surplusFitScore;

            candidates.add(new RankedDonor(d, distanceKm, totalScore, earliestExpiry));
        }

        if (candidates.isEmpty()) {
            return null;
        }

        // Priority score DESC -> Earliest FEFO expiry ASC -> Hospital proximity (distanceKm ASC) tie-breaker
        candidates.sort(Comparator
                .comparingDouble(RankedDonor::score).reversed()
                .thenComparingDouble(RankedDonor::distanceKm)
                .thenComparing(RankedDonor::earliestExpiry)
                .thenComparing(c -> c.donor().hospital.hospitalId()));

        return candidates.get(0);
    }

    private static BatchAllocationSummary allocateVirtualFefo(
            List<VirtualBatch> batches,
            int needed,
            LocalDate today,
            LocalDate nearExpiryCutoff
    ) {
        int remaining = needed;
        int totalAllocated = 0;
        boolean nearExpiryRescue = false;
        List<String> parts = new ArrayList<>();

        for (VirtualBatch b : batches) {
            if (remaining <= 0) break;
            if (b.remainingQty <= 0) continue;
            int take = Math.min(remaining, b.remainingQty);
            b.remainingQty -= take;
            remaining -= take;
            totalAllocated += take;
            if (!b.expiryDate.isAfter(nearExpiryCutoff)) {
                nearExpiryRescue = true;
            }
            long shelfDays = ChronoUnit.DAYS.between(today, b.expiryDate);
            parts.add(String.format("%s (%d units, Exp %s, %dd left)", b.batchNumber, take, b.expiryDate, shelfDays));
        }

        String summary = String.join(", ", parts);
        if (summary.length() > 245) {
            summary = summary.substring(0, 242) + "...";
        }
        return new BatchAllocationSummary(totalAllocated, nearExpiryRescue, summary);
    }

    private static String buildReasonSummary(
            ReceiverNeed receiver,
            DonorPool donor,
            int transferQty,
            double distanceKm,
            int requiredShelfLife,
            BatchAllocationSummary alloc
    ) {
        String coverText = receiver.daysOfCover != null
                ? String.format("%.1fd cover", receiver.daysOfCover.doubleValue())
                : "below target floor";
        int donorRemainingAfter = donor.usableStock - transferQty;
        String base = String.format(
                "%s needs %s %s (stock %d vs target %d, deficit %d, %s). %s holds %d usable (%d protected reserve; %d remaining post-transfer) at %.1f km; FEFO >%dd shelf life: %s.",
                receiver.hospital.name(),
                receiver.medicine.displayName(),
                receiver.medicine.unitOfMeasure().toLowerCase(Locale.ROOT),
                receiver.usableStock,
                receiver.targetStock,
                receiver.initialDeficit,
                coverText,
                donor.hospital.name(),
                donor.usableStock,
                donor.protectedStock,
                donorRemainingAfter,
                distanceKm,
                requiredShelfLife,
                alloc.summary()
        );
        return base.length() > 595 ? base.substring(0, 592) + "..." : base;
    }

    private static int classifyUrgency(int usableStock, int safetyStock, BigDecimal daysOfCover) {
        if (usableStock == 0
                || (safetyStock > 0 && usableStock <= Math.floor(safetyStock * 0.25))
                || (daysOfCover != null && daysOfCover.doubleValue() < 2.0)) {
            return 0; // CRITICAL
        }
        if (usableStock < safetyStock || (daysOfCover != null && daysOfCover.doubleValue() < 7.0)) {
            return 1; // HIGH
        }
        return 2; // MEDIUM
    }

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.pow(Math.sin(dLon / 2), 2);
        return 2.0 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(a));
    }

    private static BigDecimal round2(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(val).setScale(2, RoundingMode.HALF_UP);
    }

    private static String pairKey(Long hospitalId, Long medicineId) {
        return hospitalId + ":" + medicineId;
    }

    private static final class VirtualBatch {
        final Long batchId;
        final String batchNumber;
        final LocalDate expiryDate;
        int remainingQty;

        VirtualBatch(Long batchId, String batchNumber, LocalDate expiryDate, int remainingQty) {
            this.batchId = batchId;
            this.batchNumber = batchNumber;
            this.expiryDate = expiryDate;
            this.remainingQty = remainingQty;
        }

        LocalDate expiryDate() { return expiryDate; }
        Long batchId() { return batchId; }
    }

    private static final class ReceiverNeed {
        final HospitalInput hospital;
        final MedicineInput medicine;
        final int usableStock;
        final int minimumStock;
        final int protectedStock;
        final int targetStock;
        final int initialDeficit;
        final BigDecimal daysOfCover;
        final int urgencyRank;
        int remainingDeficit;

        ReceiverNeed(
                HospitalInput hospital, MedicineInput medicine, int usableStock, int minimumStock,
                int protectedStock, int targetStock, int initialDeficit, BigDecimal daysOfCover,
                int urgencyRank, int remainingDeficit
        ) {
            this.hospital = hospital;
            this.medicine = medicine;
            this.usableStock = usableStock;
            this.minimumStock = minimumStock;
            this.protectedStock = protectedStock;
            this.targetStock = targetStock;
            this.initialDeficit = initialDeficit;
            this.daysOfCover = daysOfCover;
            this.urgencyRank = urgencyRank;
            this.remainingDeficit = remainingDeficit;
        }

        int urgencyRank() { return urgencyRank; }
        int initialDeficit() { return initialDeficit; }
    }

    private static final class DonorPool {
        final HospitalInput hospital;
        final MedicineInput medicine;
        final int usableStock;
        final int minimumStock;
        final int protectedStock;
        final int initialSurplus;
        final int initialEligibleQty;
        final List<VirtualBatch> fefoBatches;
        int remainingSurplus;
        int remainingEligibleQty;

        DonorPool(
                HospitalInput hospital, MedicineInput medicine, int usableStock, int minimumStock,
                int protectedStock, int initialSurplus, int initialEligibleQty, List<VirtualBatch> fefoBatches,
                int remainingSurplus, int remainingEligibleQty
        ) {
            this.hospital = hospital;
            this.medicine = medicine;
            this.usableStock = usableStock;
            this.minimumStock = minimumStock;
            this.protectedStock = protectedStock;
            this.initialSurplus = initialSurplus;
            this.initialEligibleQty = initialEligibleQty;
            this.fefoBatches = fefoBatches;
            this.remainingSurplus = remainingSurplus;
            this.remainingEligibleQty = remainingEligibleQty;
        }
    }

    private record RankedDonor(
            DonorPool donor,
            double distanceKm,
            double score,
            LocalDate earliestExpiry
    ) {}

    private record BatchAllocationSummary(
            int totalAllocated,
            boolean nearExpiryRescue,
            String summary
    ) {}
}
