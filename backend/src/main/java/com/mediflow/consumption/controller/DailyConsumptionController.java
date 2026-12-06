package com.mediflow.consumption.controller;

import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import com.mediflow.consumption.dto.ConsumptionDtos;
import com.mediflow.consumption.service.DailyConsumptionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/consumption")
public class DailyConsumptionController {

    private final DailyConsumptionService consumptionService;
    private final Clock clock;

    public DailyConsumptionController(DailyConsumptionService consumptionService, Clock clock) {
        this.consumptionService = consumptionService;
        this.clock = clock;
    }

    @GetMapping
    public ApiResponse<List<ConsumptionDtos.DailyConsumptionResponse>> list(
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) Long medicineId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                consumptionService.listConsumptions(hospitalId, medicineId, fromDate, toDate),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('PHARMACIST', 'HOSPITAL_ADMIN')")
    public ApiResponse<ConsumptionDtos.RecordConsumptionResult> record(
            @Valid @RequestBody ConsumptionDtos.RecordConsumptionRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                consumptionService.recordDailyConsumption(body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }
}
