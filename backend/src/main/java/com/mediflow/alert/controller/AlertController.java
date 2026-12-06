package com.mediflow.alert.controller;

import com.mediflow.alert.domain.AlertSeverity;
import com.mediflow.alert.domain.AlertStatus;
import com.mediflow.alert.domain.AlertType;
import com.mediflow.alert.dto.AlertDtos;
import com.mediflow.alert.service.AlertEngineService;
import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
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
@RequestMapping("/api/v1/alerts")
public class AlertController {

    private final AlertEngineService alertEngineService;
    private final Clock clock;

    public AlertController(AlertEngineService alertEngineService, Clock clock) {
        this.alertEngineService = alertEngineService;
        this.clock = clock;
    }

    @GetMapping
    public ApiResponse<List<AlertDtos.AlertResponse>> list(
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) AlertStatus status,
            @RequestParam(required = false) AlertSeverity severity,
            @RequestParam(required = false) AlertType alertType,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                alertEngineService.listAlerts(hospitalId, status, severity, alertType),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/evaluate")
    @PreAuthorize("hasAnyRole('NETWORK_ADMIN', 'HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<AlertDtos.AlertEvaluationSummary> evaluateNow(HttpServletRequest request) {
        return ApiResponse.ok(
                alertEngineService.evaluateAllAlerts(),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/{id}/acknowledge")
    @PreAuthorize("hasAnyRole('NETWORK_ADMIN', 'HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<AlertDtos.AlertResponse> acknowledge(
            @PathVariable Long id,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                alertEngineService.acknowledgeAlert(id),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }
}
