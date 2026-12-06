package com.mediflow.analytics.controller;

import com.mediflow.analytics.dto.DashboardDtos;
import com.mediflow.analytics.service.DashboardAnalyticsService;
import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;

@RestController
@RequestMapping("/api/v1/analytics")
public class DashboardAnalyticsController {

    private final DashboardAnalyticsService analyticsService;
    private final Clock clock;

    public DashboardAnalyticsController(DashboardAnalyticsService analyticsService, Clock clock) {
        this.analyticsService = analyticsService;
        this.clock = clock;
    }

    @GetMapping("/dashboard")
    public ApiResponse<DashboardDtos.DashboardAnalyticsResponse> getDashboard(
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) Integer days,
            @RequestParam(required = false) String category,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                analyticsService.getDashboardAnalytics(hospitalId, days, category),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @GetMapping("/reports")
    public ApiResponse<DashboardDtos.ReportsAnalyticsResponse> getReports(
            @RequestParam(required = false) Long hospitalId,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                analyticsService.getReportsAnalytics(hospitalId),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }
}
