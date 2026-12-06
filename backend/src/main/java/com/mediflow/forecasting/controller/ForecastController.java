package com.mediflow.forecasting.controller;

import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import com.mediflow.forecasting.domain.ForecastConfidence;
import com.mediflow.forecasting.dto.ForecastDtos;
import com.mediflow.forecasting.service.DemandForecastingService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.List;

@RestController
@RequestMapping("/api/v1/forecasts")
public class ForecastController {

    private final DemandForecastingService forecastingService;
    private final Clock clock;

    public ForecastController(DemandForecastingService forecastingService, Clock clock) {
        this.forecastingService = forecastingService;
        this.clock = clock;
    }

    @GetMapping
    public ApiResponse<List<ForecastDtos.ForecastItemResponse>> list(
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) Long medicineId,
            @RequestParam(required = false) ForecastConfidence confidence,
            @RequestParam(required = false) Boolean shortageOnly,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                forecastingService.listLatestForecasts(hospitalId, medicineId, confidence, shortageOnly),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/recalculate")
    @PreAuthorize("hasAnyRole('NETWORK_ADMIN', 'HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<ForecastDtos.RecalculateSummaryResponse> recalculate(
            @RequestParam(required = false) Long hospitalId,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                forecastingService.recalculateForecasts(hospitalId),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @GetMapping("/medicine/{medicineId}/trend")
    public ApiResponse<ForecastDtos.ForecastTrendAndEvaluationResponse> trend(
            @PathVariable Long medicineId,
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) Integer horizonDays,
            @RequestParam(required = false) Integer holdoutDays,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                forecastingService.getMedicineTrendAndEvaluation(
                        hospitalId, medicineId, horizonDays, holdoutDays
                ),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @GetMapping("/evaluation")
    public ApiResponse<ForecastDtos.HeldOutEvaluationResponse> evaluate(
            @RequestParam Long medicineId,
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) Integer holdoutDays,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                forecastingService.evaluateHeldOutAccuracy(hospitalId, medicineId, holdoutDays),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }
}
