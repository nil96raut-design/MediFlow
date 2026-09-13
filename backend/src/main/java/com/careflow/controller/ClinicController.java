package com.careflow.controller;

import com.careflow.common.TenantContext;
import com.careflow.domain.Clinic;
import com.careflow.dto.CreateClinicRequest;
import com.careflow.repository.ClinicRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/clinics")
@CrossOrigin(origins = "*")
public class ClinicController {

    private final ClinicRepository clinicRepository;

    public ClinicController(ClinicRepository clinicRepository) {
        this.clinicRepository = clinicRepository;
    }

    @GetMapping
    public ResponseEntity<?> listClinics() {
        Optional<UUID> tenantIdOpt = TenantContext.getTenantId();
        if (tenantIdOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Tenant context required via Authorization token or X-Tenant-ID header"));
        }

        List<Clinic> clinics = clinicRepository.findAllByTenantId(tenantIdOpt.get());
        return ResponseEntity.ok(clinics);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getClinicById(@PathVariable UUID id) {
        Optional<UUID> tenantIdOpt = TenantContext.getTenantId();
        if (tenantIdOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Tenant context required via Authorization token or X-Tenant-ID header"));
        }

        return clinicRepository.findByIdAndTenantId(id, tenantIdOpt.get())
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Clinic not found in caller tenant domain")));
    }

    @PostMapping
    public ResponseEntity<?> createClinic(@RequestBody CreateClinicRequest request) {
        Optional<UUID> tenantIdOpt = TenantContext.getTenantId();
        if (tenantIdOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Tenant context required via Authorization token or X-Tenant-ID header"));
        }

        if (request.name() == null || request.name().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Clinic name is required"));
        }
        if (request.code() == null || request.code().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Clinic code is required"));
        }

        UUID tenantId = tenantIdOpt.get();
        if (clinicRepository.existsByTenantIdAndCode(tenantId, request.code().trim())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("error", "Clinic with code '" + request.code().trim() + "' already exists for tenant"));
        }

        Clinic clinic = new Clinic(
                tenantId,
                request.name().trim(),
                request.code().trim(),
                request.contactEmail() != null ? request.contactEmail().trim() : null,
                request.contactPhone() != null ? request.contactPhone().trim() : null
        );

        Clinic saved = clinicRepository.save(clinic);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }
}
