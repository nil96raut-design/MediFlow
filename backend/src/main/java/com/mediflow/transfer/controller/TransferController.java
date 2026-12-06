package com.mediflow.transfer.controller;

import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import com.mediflow.transfer.domain.TransferStatus;
import com.mediflow.transfer.dto.TransferDtos;
import com.mediflow.transfer.service.TransferService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.List;

@RestController
@RequestMapping("/api/v1/transfers")
public class TransferController {

    private final TransferService transferService;
    private final Clock clock;

    public TransferController(TransferService transferService, Clock clock) {
        this.transferService = transferService;
        this.clock = clock;
    }

    @GetMapping
    public ApiResponse<List<TransferDtos.TransferResponse>> list(
            @RequestParam(required = false) TransferStatus status,
            @RequestParam(required = false) String direction,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.listTransfers(status, direction),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @GetMapping("/{id}")
    public ApiResponse<TransferDtos.TransferResponse> get(
            @PathVariable Long id,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.getTransfer(id),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @GetMapping("/track/{code}")
    public ApiResponse<TransferDtos.TransferResponse> trackByCode(
            @PathVariable String code,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.trackByCode(code),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('NETWORK_ADMIN', 'HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<TransferDtos.TransferResponse> create(
            @Valid @RequestBody TransferDtos.CreateTransferRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.createTransfer(body, idempotencyKey),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('HOSPITAL_ADMIN')")
    public ApiResponse<TransferDtos.TransferResponse> approve(
            @PathVariable Long id,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.approveTransfer(id),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('HOSPITAL_ADMIN')")
    public ApiResponse<TransferDtos.TransferResponse> reject(
            @PathVariable Long id,
            @Valid @RequestBody TransferDtos.RejectTransferRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.rejectTransfer(id, body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('NETWORK_ADMIN', 'HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<TransferDtos.TransferResponse> cancel(
            @PathVariable Long id,
            @RequestBody(required = false) TransferDtos.CancelTransferRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.cancelTransfer(id, body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/{id}/dispatch")
    @PreAuthorize("hasAnyRole('HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<TransferDtos.TransferResponse> dispatch(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) TransferDtos.DispatchTransferRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.dispatchTransfer(
                        id,
                        body != null ? body.trackingCode() : null,
                        idempotencyKey
                ),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/track/{code}/dispatch")
    @PreAuthorize("hasAnyRole('HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<TransferDtos.TransferResponse> dispatchByTrackingCode(
            @PathVariable String code,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.dispatchByTrackingCode(code, idempotencyKey),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/track/{code}/receive")
    @PreAuthorize("hasAnyRole('HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<TransferDtos.TransferResponse> receiveByTrackingCode(
            @PathVariable String code,
            @Valid @RequestBody(required = false) TransferDtos.ReceiveTransferRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.receiveByTrackingCode(code, body, idempotencyKey),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/{id}/receive")
    @PreAuthorize("hasAnyRole('HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<TransferDtos.TransferResponse> receive(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) TransferDtos.ReceiveTransferRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.receiveTransfer(id, body, idempotencyKey),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/verify-qr")
    @PreAuthorize("hasAnyRole('HOSPITAL_ADMIN', 'PHARMACIST')")
    public ApiResponse<TransferDtos.TransferResponse> verifyQr(
            @Valid @RequestBody TransferDtos.VerifyQrRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                transferService.verifyQrAndReceive(body, idempotencyKey),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }
}
