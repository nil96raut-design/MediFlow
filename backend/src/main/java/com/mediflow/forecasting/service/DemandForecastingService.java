package com.mediflow.forecasting.service;

import com.mediflow.catalog.domain.HospitalMedicinePolicy;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.config.AppProperties;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.domain.DemandForecast;
import com.mediflow.forecasting.domain.ForecastConfidence;
import com.mediflow.forecasting.dto.ForecastDtos;
import com.mediflow.forecasting.repository.DemandForecastRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class DemandForecastingService {

    private static final DateTimeFormatter LABEL_FMT = DateTimeFormatter.ofPattern("MMM dd");

    private final DemandForecastRepository forecastRepository;
    private final HospitalRepository hospitalRepository;
    private final MedicineRepository medicineRepository;
    private final HospitalMedicinePolicyRepository policyRepository;
    private final InventoryBatchRepository batchRepository;
    private final DailyConsumptionRepository consumptionRepository;
    private final HospitalAccessGuard accessGuard;
    private final AppProperties appProperties;
    private final Clock clock;

    public DemandForecastingService(
            DemandForecastRepository forecastRepository,
            HospitalRepository hospitalRepository,
            MedicineRepository medicineRepository,
            HospitalMedicinePolicyRepository policyRepository,
            InventoryBatchRepository batchRepository,
            DailyConsumptionRepository consumptionRepository,
            HospitalAccessGuard accessGuard,
            AppProperties appProperties,
            Clock clock
    ) {
        this.forecastRepository = forecastRepository;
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
    public ForecastDtos.RecalculateSummaryResponse recalculateForecasts(Long requestedHospitalId) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(requestedHospitalId);
        return runRecalculationInternal(scopedHospitalId);
    }

    /**
     * Internal entry point usable by bootstrap seeding before any user JWT exists.
     */
    @Transactional
    public ForecastDtos.RecalculateSummaryResponse recalculateAllSystemForecasts() {
        return runRecalculationInternal(null);
    }

    private ForecastDtos.RecalculateSummaryResponse runRecalculationInternal(Long targetHospitalId) {
        LocalDate today = LocalDate.now(clock);
        Instant now = clock.instant();
        WmaForecastCalculator.Config cfg = WmaForecastCalculator.Config.from(appProperties);

        Map<Long, Hospital> hospitals = hospitalRepository.findAll().stream()
                .filter(Hospital::isActive)
                .filter(h -> targetHospitalId == null || h.getId().equals(targetHospitalId))
                .collect(Collectors.toMap(Hospital::getId, Function.identity()));

        Map<Long, Medicine> medicines = medicineRepository.findAll().stream()
                .filter(Medicine::isActive)
                .collect(Collectors.toMap(Medicine::getId, Function.identity()));

        Map<String, HospitalMedicinePolicy> policiesByPair = policyRepository.findAll().stream()
                .collect(Collectors.toMap(p -> pairKey(p.getHospitalId(), p.getMedicineId()), Function.identity(), (a, b) -> a));

        List<InventoryBatch> batches = batchRepository.findAll();
        Map<String, Integer> usableStockByPair = new HashMap<>();
        Set<String> allPairs = new HashSet<>();

        for (InventoryBatch batch : batches) {
            if (!hospitals.containsKey(batch.getHospitalId()) || !medicines.containsKey(batch.getMedicineId())) {
                continue;
            }
            String key = pairKey(batch.getHospitalId(), batch.getMedicineId());
            allPairs.add(key);
            if (batch.getStatus() == BatchStatus.ACTIVE && batch.getExpiryDate().isAfter(today)) {
                usableStockByPair.merge(key, batch.getQuantityOnHand(), Integer::sum);
            }
        }

        LocalDate lookbackStart = today.minusDays(cfg.longWindowDays() - 1L);
        List<DailyConsumption> recentConsumptions = consumptionRepository.searchConsumptions(
                targetHospitalId, null, lookbackStart, today
        );
        Map<String, Map<LocalDate, Integer>> dailySeriesByPair = new HashMap<>();
        for (DailyConsumption dc : recentConsumptions) {
            if (!hospitals.containsKey(dc.getHospitalId()) || !medicines.containsKey(dc.getMedicineId())) {
                continue;
            }
            String key = pairKey(dc.getHospitalId(), dc.getMedicineId());
            allPairs.add(key);
            dailySeriesByPair
                    .computeIfAbsent(key, ignored -> new HashMap<>())
                    .merge(dc.getConsumptionDate(), dc.getQuantityConsumed(), Integer::sum);
        }

        int unavailable = 0;
        int lowConfidence = 0;
        int shortageCount = 0;

        for (String pair : allPairs) {
            String[] parts = pair.split(":");
            Long hospitalId = Long.valueOf(parts[0]);
            Long medicineId = Long.valueOf(parts[1]);
            Medicine medicine = medicines.get(medicineId);

            int usableStock = usableStockByPair.getOrDefault(pair, 0);
            HospitalMedicinePolicy policy = policiesByPair.get(pair);
            int safetyStock = policy != null ? policy.getSafetyStockQty() : medicine.getDefaultSafetyStockQty();
            Integer policyReorder = policy != null ? policy.getReorderPointQty() : null;

            WmaForecastCalculator.ForecastResult calc = WmaForecastCalculator.computeForecast(
                    dailySeriesByPair.getOrDefault(pair, Map.of()),
                    today,
                    usableStock,
                    safetyStock,
                    policyReorder,
                    cfg
            );

            DemandForecast entity = forecastRepository
                    .findByHospitalIdAndMedicineIdAndForecastDate(hospitalId, medicineId, today)
                    .orElseGet(DemandForecast::new);

            entity.setHospitalId(hospitalId);
            entity.setMedicineId(medicineId);
            entity.setForecastDate(today);
            entity.setAvgLast7d(calc.avgLast7d());
            entity.setAvgLast28d(calc.avgLast28d());
            entity.setAvgDailyDemand(calc.avgDailyDemand());
            entity.setPredicted7dDemand(calc.predicted7dDemand());
            entity.setPredicted14dDemand(calc.predicted14dDemand());
            entity.setCurrentUsableStock(calc.usableStock());
            entity.setSafetyStockQty(calc.safetyStockQty());
            entity.setReorderPointQty(calc.reorderPointQty());
            entity.setPredictedShortageQty(calc.predictedShortageQty());
            entity.setDaysOfCover(calc.daysOfCover());
            entity.setConfidenceLevel(calc.confidenceLevel());
            entity.setHistoryDaysCount(calc.historyDaysCount());
            entity.setConfidenceReason(calc.confidenceReason());
            entity.setModelVersion(cfg.modelVersion());
            entity.setCalculatedAt(now);

            forecastRepository.save(entity);

            if (calc.confidenceLevel() == ForecastConfidence.UNAVAILABLE) {
                unavailable++;
            } else if (calc.confidenceLevel() == ForecastConfidence.LOW) {
                lowConfidence++;
            }
            if (calc.predictedShortageQty() > 0) {
                shortageCount++;
            }
        }

        return new ForecastDtos.RecalculateSummaryResponse(
                today,
                cfg.modelVersion(),
                allPairs.size(),
                unavailable,
                lowConfidence,
                shortageCount
        );
    }

    @Transactional
    public List<ForecastDtos.ForecastItemResponse> listLatestForecasts(
            Long requestedHospitalId,
            Long medicineId,
            ForecastConfidence confidence,
            Boolean shortageOnly
    ) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(requestedHospitalId);
        LocalDate today = LocalDate.now(clock);
        LocalDate latestDate = forecastRepository.findLatestForecastDate(scopedHospitalId).orElse(null);

        if (latestDate == null) {
            runRecalculationInternal(scopedHospitalId);
            latestDate = forecastRepository.findLatestForecastDate(scopedHospitalId).orElse(today);
        }

        Map<Long, Hospital> hospitals = hospitalRepository.findAll().stream()
                .collect(Collectors.toMap(Hospital::getId, Function.identity()));
        Map<Long, Medicine> medicines = medicineRepository.findAll().stream()
                .collect(Collectors.toMap(Medicine::getId, Function.identity()));

        List<DemandForecast> rows = forecastRepository.findForDateFiltered(
                latestDate, scopedHospitalId, medicineId, confidence
        );

        return rows.stream()
                .filter(df -> !Boolean.TRUE.equals(shortageOnly) || df.getPredictedShortageQty() > 0)
                .map(df -> toResponse(df, hospitals.get(df.getHospitalId()), medicines.get(df.getMedicineId())))
                .toList();
    }

    @Transactional
    public ForecastDtos.ForecastTrendAndEvaluationResponse getMedicineTrendAndEvaluation(
            Long requestedHospitalId,
            Long medicineId,
            Integer requestedHorizonDays,
            Integer requestedHoldoutDays
    ) {
        Long hospitalId = resolveSingleHospitalForPair(requestedHospitalId, medicineId);
        Medicine medicine = medicineRepository.findById(medicineId)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Medicine not found."));
        Hospital hospital = hospitalRepository.findById(hospitalId)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Hospital not found."));

        LocalDate today = LocalDate.now(clock);
        WmaForecastCalculator.Config cfg = WmaForecastCalculator.Config.from(appProperties);
        int horizonDays = requestedHorizonDays != null ? Math.max(7, Math.min(28, requestedHorizonDays)) : 14;

        // Fetch sufficient history for both 28d lookback + backtest evaluation
        int totalFetchDays = cfg.longWindowDays() + cfg.minBacktestWarmupDays() + 28;
        LocalDate fetchStart = today.minusDays(totalFetchDays);
        Map<LocalDate, Integer> dailyTotals = loadDailyConsumptionMap(hospitalId, medicineId, fetchStart, today);

        int usableStock = batchRepository.findAll().stream()
                .filter(b -> b.getHospitalId().equals(hospitalId)
                        && b.getMedicineId().equals(medicineId)
                        && b.getStatus() == BatchStatus.ACTIVE
                        && b.getExpiryDate().isAfter(today))
                .mapToInt(InventoryBatch::getQuantityOnHand)
                .sum();

        HospitalMedicinePolicy policy = policyRepository.findByHospitalIdAndMedicineId(hospitalId, medicineId).orElse(null);
        int safetyStock = policy != null ? policy.getSafetyStockQty() : medicine.getDefaultSafetyStockQty();
        Integer policyReorder = policy != null ? policy.getReorderPointQty() : null;

        WmaForecastCalculator.ForecastResult calc = WmaForecastCalculator.computeForecast(
                dailyTotals, today, usableStock, safetyStock, policyReorder, cfg
        );

        WmaForecastCalculator.BacktestResult backtest = WmaForecastCalculator.evaluateWalkForward(
                dailyTotals, today, requestedHoldoutDays, cfg
        );

        DemandForecast stored = forecastRepository
                .findByHospitalIdAndMedicineIdAndForecastDate(hospitalId, medicineId, today)
                .orElse(null);

        ForecastDtos.ForecastItemResponse forecastItem = stored != null
                ? toResponse(stored, hospital, medicine)
                : new ForecastDtos.ForecastItemResponse(
                0L,
                hospitalId,
                hospital.getName(),
                medicineId,
                medicine.getMedicineCode(),
                formatMedicineName(medicine),
                medicine.getUnitOfMeasure(),
                medicine.getCategory(),
                today,
                calc.avgLast7d(),
                calc.avgLast28d(),
                calc.avgDailyDemand(),
                calc.predicted7dDemand(),
                calc.predicted14dDemand(),
                calc.usableStock(),
                calc.safetyStockQty(),
                calc.reorderPointQty(),
                calc.predictedShortageQty(),
                calc.daysOfCover(),
                calc.confidenceLevel(),
                calc.historyDaysCount(),
                calc.confidenceReason(),
                calc.riskLevel(),
                cfg.modelVersion(),
                clock.instant()
        );

        Map<LocalDate, BigDecimal> backtestPredByDate = backtest.steps().stream()
                .collect(Collectors.toMap(
                        WmaForecastCalculator.EvaluationStep::date,
                        WmaForecastCalculator.EvaluationStep::predictedConsumption
                ));

        List<ForecastDtos.ForecastTrendPoint> series = new ArrayList<>();
        LocalDate histStart = today.minusDays(cfg.longWindowDays() - 1L);

        // 1. Historical window (last 28 days)
        for (LocalDate d = histStart; !d.isAfter(today); d = d.plusDays(1)) {
            int consumed = dailyTotals.getOrDefault(d, 0);
            BigDecimal backtestPred = backtestPredByDate.get(d);
            // Anchor current usable stock & predicted daily forecast on today's point so lines join smoothly
            Integer stockPoint = d.equals(today) ? calc.usableStock() : null;
            BigDecimal predPoint = backtestPred != null
                    ? backtestPred
                    : (d.equals(today) ? calc.avgDailyDemand() : null);
            series.add(new ForecastDtos.ForecastTrendPoint(
                    d,
                    d.format(LABEL_FMT),
                    "HISTORICAL",
                    consumed,
                    predPoint,
                    stockPoint,
                    calc.reorderPointQty()
            ));
        }

        // 2. Projected forecast horizon (next 7d / 14d)
        for (int dayOffset = 1; dayOffset <= horizonDays; dayOffset++) {
            LocalDate futureDate = today.plusDays(dayOffset);
            int projectedStock = Math.max(0, (int) Math.round(calc.usableStock() - calc.rawDailyDemand() * dayOffset));
            series.add(new ForecastDtos.ForecastTrendPoint(
                    futureDate,
                    futureDate.format(LABEL_FMT),
                    "FORECAST",
                    null,
                    calc.avgDailyDemand(),
                    projectedStock,
                    calc.reorderPointQty()
            ));
        }

        ForecastDtos.HeldOutEvaluationResponse evalResp = toEvaluationResponse(
                hospital, medicine, cfg.modelVersion(), backtest
        );

        return new ForecastDtos.ForecastTrendAndEvaluationResponse(forecastItem, series, evalResp);
    }

    @Transactional(readOnly = true)
    public ForecastDtos.HeldOutEvaluationResponse evaluateHeldOutAccuracy(
            Long requestedHospitalId,
            Long medicineId,
            Integer requestedHoldoutDays
    ) {
        Long hospitalId = resolveSingleHospitalForPair(requestedHospitalId, medicineId);
        Medicine medicine = medicineRepository.findById(medicineId)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Medicine not found."));
        Hospital hospital = hospitalRepository.findById(hospitalId)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Hospital not found."));

        LocalDate today = LocalDate.now(clock);
        WmaForecastCalculator.Config cfg = WmaForecastCalculator.Config.from(appProperties);
        int totalFetchDays = cfg.longWindowDays() + cfg.minBacktestWarmupDays() + 28;
        Map<LocalDate, Integer> dailyTotals = loadDailyConsumptionMap(
                hospitalId, medicineId, today.minusDays(totalFetchDays), today
        );

        WmaForecastCalculator.BacktestResult backtest = WmaForecastCalculator.evaluateWalkForward(
                dailyTotals, today, requestedHoldoutDays, cfg
        );

        return toEvaluationResponse(hospital, medicine, cfg.modelVersion(), backtest);
    }

    private Long resolveSingleHospitalForPair(Long requestedHospitalId, Long medicineId) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(requestedHospitalId);
        if (scopedHospitalId != null) {
            return scopedHospitalId;
        }
        // Network Admin omitted hospitalId: pick hospital with latest forecast or active stock for this medicine
        return forecastRepository.findLatestForecastDate(null)
                .flatMap(d -> forecastRepository.findForDateFiltered(d, null, medicineId, null).stream().findFirst())
                .map(DemandForecast::getHospitalId)
                .or(() -> batchRepository.findAll().stream()
                        .filter(b -> b.getMedicineId().equals(medicineId))
                        .map(InventoryBatch::getHospitalId)
                        .findFirst())
                .or(() -> hospitalRepository.findAll().stream()
                        .filter(Hospital::isActive)
                        .min(Comparator.comparing(Hospital::getId))
                        .map(Hospital::getId))
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "No active hospital found."));
    }

    private Map<LocalDate, Integer> loadDailyConsumptionMap(
            Long hospitalId,
            Long medicineId,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        List<DailyConsumption> rows = consumptionRepository.findForHospitalMedicineWindow(
                hospitalId, medicineId, fromDate, toDate
        );
        Map<LocalDate, Integer> dailyTotals = new HashMap<>();
        for (DailyConsumption dc : rows) {
            dailyTotals.merge(dc.getConsumptionDate(), dc.getQuantityConsumed(), Integer::sum);
        }
        return dailyTotals;
    }

    private ForecastDtos.ForecastItemResponse toResponse(
            DemandForecast df,
            Hospital hospital,
            Medicine medicine
    ) {
        String risk = WmaForecastCalculator.classifyRisk(
                df.getCurrentUsableStock(),
                df.getSafetyStockQty(),
                df.getReorderPointQty(),
                df.getDaysOfCover(),
                df.getConfidenceLevel()
        );
        return new ForecastDtos.ForecastItemResponse(
                df.getId(),
                df.getHospitalId(),
                hospital != null ? hospital.getName() : "Hospital #" + df.getHospitalId(),
                df.getMedicineId(),
                medicine != null ? medicine.getMedicineCode() : "MED-" + df.getMedicineId(),
                medicine != null ? formatMedicineName(medicine) : "Medicine #" + df.getMedicineId(),
                medicine != null ? medicine.getUnitOfMeasure() : "UNITS",
                medicine != null ? medicine.getCategory() : "General",
                df.getForecastDate(),
                df.getAvgLast7d(),
                df.getAvgLast28d(),
                df.getAvgDailyDemand(),
                df.getPredicted7dDemand(),
                df.getPredicted14dDemand(),
                df.getCurrentUsableStock(),
                df.getSafetyStockQty(),
                df.getReorderPointQty(),
                df.getPredictedShortageQty(),
                df.getDaysOfCover(),
                df.getConfidenceLevel(),
                df.getHistoryDaysCount(),
                df.getConfidenceReason(),
                risk,
                df.getModelVersion(),
                df.getCalculatedAt()
        );
    }

    private ForecastDtos.HeldOutEvaluationResponse toEvaluationResponse(
            Hospital hospital,
            Medicine medicine,
            String modelVersion,
            WmaForecastCalculator.BacktestResult backtest
    ) {
        List<ForecastDtos.EvaluationPoint> points = backtest.steps().stream()
                .map(s -> new ForecastDtos.EvaluationPoint(
                        s.date(),
                        s.actualConsumption(),
                        s.predictedConsumption(),
                        s.absoluteError(),
                        s.percentageError()
                ))
                .toList();

        return new ForecastDtos.HeldOutEvaluationResponse(
                hospital.getId(),
                hospital.getName(),
                medicine.getId(),
                medicine.getMedicineCode(),
                formatMedicineName(medicine),
                modelVersion,
                backtest.status(),
                backtest.holdoutDaysRequested(),
                backtest.evaluatedPointsCount(),
                backtest.mapeEvaluatedPointsCount(),
                backtest.mae(),
                backtest.mape(),
                backtest.note(),
                points
        );
    }

    private static String pairKey(Long hospitalId, Long medicineId) {
        return hospitalId + ":" + medicineId;
    }

    private static String formatMedicineName(Medicine m) {
        return m.getGenericName() + " " + m.getStrength() + " (" + m.getDosageForm() + ")";
    }
}
