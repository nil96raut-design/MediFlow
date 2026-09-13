package com.careflow.controller;

import com.careflow.common.TenantContext;
import com.careflow.domain.Doctor;
import com.careflow.dto.CreateDoctorRequest;
import com.careflow.repository.DoctorRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/doctors")
@CrossOrigin(origins = "*")
public class DoctorController {

    private final DoctorRepository doctorRepository;

    public DoctorController(DoctorRepository doctorRepository) {
        this.doctorRepository = doctorRepository;
    }

    @GetMapping
    public ResponseEntity<?> listDoctors() {
        Optional<UUID> tenantIdOpt = TenantContext.getTenantId();
        if (tenantIdOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Tenant context required via Authorization token or X-Tenant-ID header"));
        }

        List<Doctor> doctors = doctorRepository.findAllByTenantId(tenantIdOpt.get());
        return ResponseEntity.ok(doctors);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getDoctorById(@PathVariable UUID id) {
        Optional<UUID> tenantIdOpt = TenantContext.getTenantId();
        if (tenantIdOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Tenant context required via Authorization token or X-Tenant-ID header"));
        }

        return doctorRepository.findByIdAndTenantId(id, tenantIdOpt.get())
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Doctor not found in caller tenant domain")));
    }

    @PostMapping
    public ResponseEntity<?> createDoctor(@RequestBody CreateDoctorRequest request) {
        Optional<UUID> tenantIdOpt = TenantContext.getTenantId();
        if (tenantIdOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Tenant context required via Authorization token or X-Tenant-ID header"));
        }

        if (request.name() == null || request.name().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Doctor name is required"));
        }
        if (request.specialty() == null || request.specialty().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Doctor specialty is required"));
        }

        UUID tenantId = tenantIdOpt.get();
        Doctor doctor = new Doctor(
                tenantId,
                request.name().trim(),
                request.specialty().trim()
        );

        Doctor saved = doctorRepository.save(doctor);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }
}
