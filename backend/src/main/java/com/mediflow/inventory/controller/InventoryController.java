package com.mediflow.inventory.controller;

import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.service.InventoryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.List;

@RestController
@RequestMapping("/api/v1/inventory")
public class InventoryController {

    private final InventoryService inventoryService;
    private final Clock clock;

    public InventoryController(InventoryService inventoryService, Clock clock) {
        this.inventoryService = inventoryService;
        this.clock = clock;
    }

    @GetMapping("/batches")
    public ApiResponse<List<InventoryDtos.BatchResponse>> listBatches(
            @RequestParam(required = false) Long hospitalId,
            @RequestParam(required = false) Long medicineId,
            @RequestParam(required = false) BatchStatus status,
            @RequestParam(required = false) Integer expiringWithinDays,
            @RequestParam(name = "q", required = false) String query,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                inventoryService.listBatches(hospitalId, medicineId, status, expiringWithinDays, query),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @GetMapping("/summary")
    public ApiResponse<List<InventoryDtos.InventorySummaryResponse>> summarize(
            @RequestParam(required = false) Long hospitalId,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                inventoryService.summarizeInventory(hospitalId),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/opening-stock")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('PHARMACIST', 'HOSPITAL_ADMIN')")
    public ApiResponse<InventoryDtos.StockOperationResponse> recordOpeningStock(
            @Valid @RequestBody InventoryDtos.OpeningStockRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                inventoryService.recordOpeningStock(body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/purchase-receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('PHARMACIST', 'HOSPITAL_ADMIN')")
    public ApiResponse<InventoryDtos.StockOperationResponse> recordPurchaseReceipt(
            @Valid @RequestBody InventoryDtos.PurchaseReceiptRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                inventoryService.recordPurchaseReceipt(body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/consumption")
    @PreAuthorize("hasAnyRole('PHARMACIST', 'HOSPITAL_ADMIN')")
    public ApiResponse<InventoryDtos.StockOperationResponse> recordConsumption(
            @Valid @RequestBody InventoryDtos.ConsumptionRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                inventoryService.recordConsumption(body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/adjustments")
    @PreAuthorize("hasAnyRole('PHARMACIST', 'HOSPITAL_ADMIN')")
    public ApiResponse<InventoryDtos.StockOperationResponse> recordAdjustment(
            @Valid @RequestBody InventoryDtos.StockAdjustmentRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                inventoryService.recordAdjustment(body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping("/batches/{id}/write-off-expired")
    @PreAuthorize("hasAnyRole('PHARMACIST', 'HOSPITAL_ADMIN')")
    public ApiResponse<InventoryDtos.StockOperationResponse> writeOffExpired(
            @PathVariable Long id,
            @RequestParam(required = false) String reason,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                inventoryService.writeOffExpiredBatch(id, reason),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }
}
