package com.mediflow.redistribution.service;

import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.HospitalMedicinePolicy;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.config.AppProperties;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.service.WmaForecastCalculator;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.redistribution.domain.RecommendationStatus;
import com.mediflow.redistribution.domain.RedistributionRecommendation;
import com.mediflow.redistribution.dto.RedistributionDtos;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class RedistributionService {

    private final RedistributionRecommendationRepository recommendationRepository;
    private final HospitalRepository hospitalRepository;
    private final MedicineRepository medicineRepository;
    private final HospitalMedicinePolicyRepository policyRepository;
    private final InventoryBatchRepository batchRepository;
    private final DailyConsumptionRepository consumptionRepository;
    private final HospitalAccessGuard accessGuard;
    private final AppProperties appProperties;
    private final Clock clock;

    public RedistributionService(
            RedistributionRecommendationRepository recommendationRepository,
            HospitalRepository hospitalRepository,
            MedicineRepository medicineRepository,
            HospitalMedicinePolicyRepository policyRepository,
            InventoryBatchRepository batchRepository,
            DailyConsumptionRepository consumptionRepository,
            HospitalAccessGuard accessGuard,
            AppProperties appProperties,
            Clock clock
    ) {
        this.recommendationRepository = recommendationRepository;
        this.hospitalRepository = hospitalRepository;
        this.medicineRepository = medicineRepository;
        this.policyRepository = policyRepository;
        this.batchRepository = batchRepository;
        this.consumptionRepository = consumptionRepository;
        this.accessGuard = accessGuard;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    @Transactional
    public RedistributionDtos.GenerateSummaryResponse generateRecommendations() {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        Long callerHospitalId = principal.role() == UserRole.NETWORK_ADMIN
                ? null
                : accessGuard.requireHospitalContext();

        return runGenerationInternal(callerHospitalId);
    }

    @Transactional
    public RedistributionDtos.GenerateSummaryResponse generateSystemRecommendations() {
        return runGenerationInternal(null);
    }

    private RedistributionDtos.GenerateSummaryResponse runGenerationInternal(Long scopedCallerHospitalId) {
        LocalDate today = LocalDate.now(clock);
        Instant now = clock.instant();
        RedistributionMatcher.Config rCfg = RedistributionMatcher.Config.from(appProperties);
        WmaForecastCalculator.Config fCfg = WmaForecastCalculator.Config.from(appProperties);

        List<Hospital> activeHospitals = hospitalRepository.findAll().stream()
                .filter(Hospital::isActive)
                .toList();
        List<Medicine> activeMedicines = medicineRepository.findAll().stream()
                .filter(Medicine::isActive)
                .toList();
        List<InventoryBatch> allBatches = batchRepository.findAll();

        LocalDate lookbackStart = today.minusDays(fCfg.longWindowDays() - 1L);
        List<DailyConsumption> consumptions = consumptionRepository.searchConsumptions(null, null, lookbackStart, today);

        Map<String, Map<LocalDate, Integer>> dailySeriesByPair = new HashMap<>();
        for (DailyConsumption dc : consumptions) {
            dailySeriesByPair
                    .computeIfAbsent(pairKey(dc.getHospitalId(), dc.getMedicineId()), ignored -> new HashMap<>())
                    .merge(dc.getConsumptionDate(), dc.getQuantityConsumed(), Integer::sum);
        }

        Map<String, Double> avgDemandByPair = new HashMap<>();
        for (Map.Entry<String, Map<LocalDate, Integer>> e : dailySeriesByPair.entrySet()) {
            var calc = WmaForecastCalculator.computeForecast(e.getValue(), today, 0, 0, null, fCfg);
            avgDemandByPair.put(e.getKey(), calc.rawDailyDemand());
        }

        Map<String, RedistributionMatcher.PairPolicy> policyByPair = policyRepository.findAll().stream()
                .collect(Collectors.toMap(
                        p -> pairKey(p.getHospitalId(), p.getMedicineId()),
                        p -> new RedistributionMatcher.PairPolicy(p.getSafetyStockQty(), p.getReorderPointQty()),
                        (a, b) -> a
                ));

        List<RedistributionMatcher.HospitalInput> hospitalInputs = activeHospitals.stream()
                .map(h -> new RedistributionMatcher.HospitalInput(
                        h.getId(), h.getName(), h.getLatitude().doubleValue(), h.getLongitude().doubleValue()
                ))
                .toList();

        List<RedistributionMatcher.MedicineInput> medicineInputs = activeMedicines.stream()
                .map(m -> new RedistributionMatcher.MedicineInput(
                        m.getId(), m.getMedicineCode(), m.getGenericName(), m.getDosageForm(),
                        m.getStrength(), m.getUnitOfMeasure(), m.getDefaultSafetyStockQty(), m.getMinShelfLifeDays()
                ))
                .toList();

        List<RedistributionMatcher.BatchInput> batchInputs = allBatches.stream()
                .map(b -> new RedistributionMatcher.BatchInput(
                        b.getId(), b.getHospitalId(), b.getMedicineId(), b.getBatchNumber(),
                        b.getExpiryDate(), b.getQuantityOnHand(), b.getStatus()
                ))
                .toList();

        List<RedistributionMatcher.CandidateRecommendation> candidates = RedistributionMatcher.generateMatches(
                hospitalInputs, medicineInputs, batchInputs, avgDemandByPair, policyByPair, today, rCfg
        );

        // Expire previous un-converted SUGGESTED rows in caller's visibility scope before inserting fresh ones
        int expiredCount = 0;
        for (RedistributionRecommendation existing : recommendationRepository.findByStatus(RecommendationStatus.SUGGESTED)) {
            if (scopedCallerHospitalId == null
                    || existing.getDonorHospitalId().equals(scopedCallerHospitalId)
                    || existing.getReceiverHospitalId().equals(scopedCallerHospitalId)) {
                existing.setStatus(RecommendationStatus.EXPIRED);
                recommendationRepository.save(existing);
                expiredCount++;
            }
        }

        Instant expiresAt = now.plus(rCfg.recommendationTtlHours(), ChronoUnit.HOURS);
        int created = 0;

        for (RedistributionMatcher.CandidateRecommendation c : candidates) {
            if (scopedCallerHospitalId != null
                    && !c.donorHospitalId().equals(scopedCallerHospitalId)
                    && !c.receiverHospitalId().equals(scopedCallerHospitalId)) {
                continue;
            }

            RedistributionRecommendation rec = new RedistributionRecommendation();
            rec.setDonorHospitalId(c.donorHospitalId());
            rec.setReceiverHospitalId(c.receiverHospitalId());
            rec.setMedicineId(c.medicineId());
            rec.setRecommendedQty(c.recommendedQty());
            rec.setDonorUsableStock(c.donorUsableStock());
            rec.setDonorSafetyStock(c.donorSafetyStock());
            rec.setDonorProtectedStock(c.donorProtectedStock());
            rec.setDonorSurplus(c.donorSurplus());
            rec.setEligibleBatchQty(c.eligibleBatchQty());
            rec.setReceiverUsableStock(c.receiverUsableStock());
            rec.setDestinationTargetStock(c.destinationTargetStock());
            rec.setDestinationDeficit(c.destinationDeficit());
            rec.setReceiverDaysOfCover(c.receiverDaysOfCover());
            rec.setDistanceKm(c.distanceKm());
            rec.setPriorityScore(c.priorityScore());
            rec.setNearExpiryRescue(c.nearExpiryRescue());
            rec.setFefoBatchSummary(c.fefoBatchSummary());
            rec.setReasonSummary(c.reasonSummary());
            rec.setStatus(RecommendationStatus.SUGGESTED);
            rec.setGeneratedAt(now);
            rec.setExpiresAt(expiresAt);

            recommendationRepository.save(rec);
            created++;
        }

        return new RedistributionDtos.GenerateSummaryResponse(created, expiredCount, now);
    }

    @Transactional(readOnly = true)
    public List<RedistributionDtos.RecommendationResponse> listRecommendations(RecommendationStatus status) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(null);
        Instant now = clock.instant();
        RecommendationStatus filterStatus = status != null ? status : RecommendationStatus.SUGGESTED;

        List<RedistributionRecommendation> rows = recommendationRepository.searchRecommendations(
                scopedHospitalId, filterStatus, now
        );
        if (rows.isEmpty()) {
            return List.of();
        }

        Map<Long, Hospital> hospitals = hospitalRepository.findAll().stream()
                .collect(Collectors.toMap(Hospital::getId, Function.identity()));
        Map<Long, Medicine> medicines = medicineRepository.findAll().stream()
                .collect(Collectors.toMap(Medicine::getId, Function.identity()));

        return rows.stream()
                .map(r -> toResponse(r, hospitals, medicines))
                .toList();
    }

    @Transactional
    public RedistributionDtos.RecommendationResponse dismissRecommendation(Long id) {
        RedistributionRecommendation rec = recommendationRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Recommendation not found."));

        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        if (principal.role() != UserRole.NETWORK_ADMIN) {
            Long callerHospitalId = accessGuard.requireHospitalContext();
            if (!rec.getDonorHospitalId().equals(callerHospitalId)
                    && !rec.getReceiverHospitalId().equals(callerHospitalId)) {
                throw new DomainException(
                        ErrorCode.HOSPITAL_ACCESS_DENIED,
                        "Cannot dismiss a recommendation outside your hospital."
                );
            }
        }

        if (rec.getStatus() == RecommendationStatus.DISMISSED) {
            throw new DomainException(ErrorCode.DUPLICATE_TRANSFER_OPERATION, "Recommendation already dismissed.");
        }
        if (rec.getStatus() != RecommendationStatus.SUGGESTED) {
            throw new DomainException(
                    ErrorCode.INVALID_STATE_TRANSITION,
                    "Only SUGGESTED recommendations can be dismissed."
            );
        }

        rec.setStatus(RecommendationStatus.DISMISSED);
        RedistributionRecommendation saved = recommendationRepository.save(rec);

        Map<Long, Hospital> hospitals = hospitalRepository.findAll().stream()
                .collect(Collectors.toMap(Hospital::getId, Function.identity()));
        Map<Long, Medicine> medicines = medicineRepository.findAll().stream()
                .collect(Collectors.toMap(Medicine::getId, Function.identity()));

        return toResponse(saved, hospitals, medicines);
    }

    private RedistributionDtos.RecommendationResponse toResponse(
            RedistributionRecommendation r,
            Map<Long, Hospital> hospitals,
            Map<Long, Medicine> medicines
    ) {
        Hospital donor = hospitals.get(r.getDonorHospitalId());
        Hospital receiver = hospitals.get(r.getReceiverHospitalId());
        Medicine med = medicines.get(r.getMedicineId());

        return new RedistributionDtos.RecommendationResponse(
                r.getId(),
                r.getDonorHospitalId(),
                donor != null ? donor.getName() : "Hospital #" + r.getDonorHospitalId(),
                r.getReceiverHospitalId(),
                receiver != null ? receiver.getName() : "Hospital #" + r.getReceiverHospitalId(),
                r.getMedicineId(),
                med != null ? med.getMedicineCode() : "-",
                med != null ? med.getGenericName() + " " + med.getStrength() + " (" + med.getDosageForm() + ")" : "-",
                med != null ? med.getDosageForm() : "-",
                med != null ? med.getStrength() : "-",
                med != null ? med.getUnitOfMeasure() : "UNITS",
                r.getRecommendedQty(),
                r.getDonorUsableStock(),
                r.getDonorSafetyStock(),
                r.getDonorProtectedStock(),
                r.getDonorSurplus(),
                r.getEligibleBatchQty(),
                r.getReceiverUsableStock(),
                r.getDestinationTargetStock(),
                r.getDestinationDeficit(),
                r.getReceiverDaysOfCover(),
                r.getDistanceKm(),
                r.getPriorityScore(),
                r.isNearExpiryRescue(),
                r.getFefoBatchSummary(),
                r.getReasonSummary(),
                r.getStatus(),
                r.getGeneratedAt(),
                r.getExpiresAt()
        );
    }

    private static String pairKey(Long hospitalId, Long medicineId) {
        return hospitalId + ":" + medicineId;
    }
}
