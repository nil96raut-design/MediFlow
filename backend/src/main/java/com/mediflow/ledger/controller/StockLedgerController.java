package com.mediflow.ledger.controller;

import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.dto.StockMovementDto;
import com.mediflow.ledger.service.StockLedgerService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/ledger")
public class StockLedgerController {

    private final StockLedgerService ledgerService;
    private final HospitalAccessGuard accessGuard;
    private final Clock clock;

    public StockLedgerController(
            StockLedgerService ledgerService,
            HospitalAccessGuard accessGuard,
            Clock clock
    ) {
        this.ledgerService = ledgerService;
        this.accessGuard = accessGuard;
        this.clock = clock;
    }

    @GetMapping("/movements")
    public ApiResponse<List<StockMovementDto>> listMovements(
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) Long medicineId,
            @RequestParam(required = false) Long batchId,
            @RequestParam(required = false) MovementType movementType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            HttpServletRequest request
    ) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(hospitalId);
        return ApiResponse.ok(
                ledgerService.listMovements(scopedHospitalId, medicineId, batchId, movementType, from, to),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }
}
