package com.mediflow.catalog.controller;

import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.dto.MedicineDtos;
import com.mediflow.catalog.service.MedicineService;
import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.List;

@RestController
@RequestMapping("/api/v1/medicines")
public class MedicineController {

    private final MedicineService medicineService;
    private final Clock clock;

    public MedicineController(MedicineService medicineService, Clock clock) {
        this.medicineService = medicineService;
        this.clock = clock;
    }

    @GetMapping
    public ApiResponse<List<MedicineDtos.MedicineResponse>> list(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "storageType", required = false) StorageType storageType,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "activeOnly", defaultValue = "false") boolean activeOnly,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                medicineService.search(query, storageType, category, activeOnly),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @GetMapping("/{id}")
    public ApiResponse<MedicineDtos.MedicineResponse> getById(
            @PathVariable Long id,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                medicineService.getById(id),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('NETWORK_ADMIN')")
    public ApiResponse<MedicineDtos.MedicineResponse> create(
            @Valid @RequestBody MedicineDtos.CreateMedicineRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                medicineService.create(body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('NETWORK_ADMIN')")
    public ApiResponse<MedicineDtos.MedicineResponse> replace(
            @PathVariable Long id,
            @Valid @RequestBody MedicineDtos.UpdateMedicineRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                medicineService.update(id, body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('NETWORK_ADMIN')")
    public ApiResponse<MedicineDtos.MedicineResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody MedicineDtos.UpdateMedicineRequest body,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                medicineService.update(id, body),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('NETWORK_ADMIN')")
    public ApiResponse<MedicineDtos.MedicineResponse> deactivate(
            @PathVariable Long id,
            HttpServletRequest request
    ) {
        return ApiResponse.ok(
                medicineService.deactivate(id),
                RequestIdFilter.resolveRequestId(request),
                clock.instant()
        );
    }
}
