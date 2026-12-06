package com.mediflow.redistribution.controller;

import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import com.mediflow.redistribution.domain.RecommendationStatus;
import com.mediflow.redistribution.dto.RedistributionDtos;
import com.mediflow.redistribution.service.RedistributionService;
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
@RequestMapping("/api/v1/redistribution")
public class RedistributionController {

    private final RedistributionService redistributionService;
    private final Clock clock;

    public RedistributionController(RedistributionService redistributionService, Clock clock) {
        this.redistributionService = redistributionService;
        this.clock = clock;
    }

    @PostMapping("/generate")
    @PreAuthorize("hasAnyRole('NETWORK_ADMIN', 'HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<RedistributionDtos.GenerateSummaryResponse> generate(HttpServletRequest request) {
        return ApiResponse.ok(
                redistributionService.generateRecommendations(),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @GetMapping("/recommendations")
    public ApiResponse<List<RedistributionDtos.RecommendationResponse>> list(
            @RequestParam(required = false) RecommendationStatus status,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                redistributionService.listRecommendations(status),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/recommendations/{id}/dismiss")
    @PreAuthorize("hasAnyRole('NETWORK_ADMIN', 'HOSPITAL_ADMIN')")
    public ApiResponse<RedistributionDtos.RecommendationResponse> dismiss(
            @PathVariable Long id,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                redistributionService.dismissRecommendation(id),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }
}
