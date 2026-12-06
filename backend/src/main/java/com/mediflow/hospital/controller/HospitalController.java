package com.mediflow.hospital.controller;

import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.config.AppProperties;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/hospitals")
public class HospitalController {

    private final HospitalRepository hospitalRepository;
    private final InventoryBatchRepository batchRepository;
    private final MedicineRepository medicineRepository;
    private final AppProperties appProperties;
    private final HospitalAccessGuard accessGuard;
    private final Clock clock;

    public HospitalController(
            HospitalRepository hospitalRepository,
            InventoryBatchRepository batchRepository,
            MedicineRepository medicineRepository,
            AppProperties appProperties,
            HospitalAccessGuard accessGuard,
            Clock clock
    ) {
        this.hospitalRepository = hospitalRepository;
        this.batchRepository = batchRepository;
        this.medicineRepository = medicineRepository;
        this.appProperties = appProperties;
        this.accessGuard = accessGuard;
        this.clock = clock;
    }

    @GetMapping
    public ApiResponse<List<HospitalSummary>> listHospitals(HttpServletRequest httpRequest) {
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        List<Hospital> hospitals = principal.role() == UserRole.NETWORK_ADMIN
                ? hospitalRepository.findAll()
                : hospitalRepository.findById(principal.hospitalId()).map(List::of).orElse(List.of());

        List<HospitalSummary> payload = hospitals.stream()
                .map(h -> new HospitalSummary(h.getId(), h.getHospitalCode(), h.getName(), h.getCity(), h.getState(), h.isActive()))
                .toList();

        return ApiResponse.ok(payload, RequestIdFilter.resolveRequestId(httpRequest), clock.instant());
    }

    @GetMapping("/directory")
    public ApiResponse<List<HospitalSummary>> directory(HttpServletRequest httpRequest) {
        accessGuard.currentPrincipal();
        List<HospitalSummary> payload = hospitalRepository.findAll().stream()
                .filter(Hospital::isActive)
                .map(h -> new HospitalSummary(h.getId(), h.getHospitalCode(), h.getName(), h.getCity(), h.getState(), h.isActive()))
                .toList();
        return ApiResponse.ok(payload, RequestIdFilter.resolveRequestId(httpRequest), clock.instant());
    }

    @GetMapping("/overview")
    public ApiResponse<List<HospitalOverview>> overview(HttpServletRequest httpRequest) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(null);
        LocalDate today = LocalDate.now(clock);
        int expiringDays = appProperties.alerts() != null && appProperties.alerts().expiringSoonDays() > 0
                ? appProperties.alerts().expiringSoonDays()
                : 45;
        LocalDate expiringCutoff = today.plusDays(expiringDays);

        List<Hospital> hospitals = hospitalRepository.findAll().stream()
                .filter(h -> scopedHospitalId == null || h.getId().equals(scopedHospitalId))
                .toList();

        Map<Long, Medicine> medicines = medicineRepository.findAll().stream()
                .filter(Medicine::isActive)
                .collect(Collectors.toMap(Medicine::getId, Function.identity()));

        List<InventoryBatch> batches = batchRepository.searchBatches(scopedHospitalId, null, null, today, null);
        Map<Long, List<InventoryBatch>> batchesByHosp = batches.stream()
                .collect(Collectors.groupingBy(InventoryBatch::getHospitalId));

        List<HospitalOverview> payload = hospitals.stream().map(h -> {
            List<InventoryBatch> hospBatches = batchesByHosp.getOrDefault(h.getId(), List.of());
            long usableUnits = 0;
            int expiringSoonCount = 0;
            int expiredCount = 0;
            int activeBatchCount = 0;
            Map<Long, Long> usableByMed = new HashMap<>();

            for (InventoryBatch b : hospBatches) {
                boolean dateExpired = !b.getExpiryDate().isAfter(today);
                if (b.getStatus() == BatchStatus.EXPIRED || dateExpired) {
                    if (b.getQuantityOnHand() > 0) expiredCount++;
                } else if (b.getStatus() == BatchStatus.ACTIVE && b.getQuantityOnHand() > 0) {
                    activeBatchCount++;
                    usableUnits += b.getQuantityOnHand();
                    usableByMed.merge(b.getMedicineId(), (long) b.getQuantityOnHand(), Long::sum);
                    if (!b.getExpiryDate().isAfter(expiringCutoff)) {
                        expiringSoonCount++;
                    }
                }
            }

            int criticalCount = 0;
            for (Map.Entry<Long, Long> entry : usableByMed.entrySet()) {
                Medicine med = medicines.get(entry.getKey());
                if (med != null && entry.getValue() < med.getDefaultSafetyStockQty()) {
                    criticalCount++;
                }
            }

            int trackedSkus = usableByMed.size();
            int healthScore = trackedSkus == 0
                    ? 100
                    : Math.max(0, Math.min(100, 100 - (criticalCount * 18) - (expiringSoonCount * 8) - (expiredCount * 12)));

            return new HospitalOverview(
                    h.getId(),
                    h.getHospitalCode(),
                    h.getName(),
                    h.getCity(),
                    h.getState(),
                    h.getLatitude(),
                    h.getLongitude(),
                    h.getContactPhone(),
                    h.getContactEmail(),
                    h.isActive(),
                    usableUnits,
                    criticalCount,
                    expiringSoonCount,
                    expiredCount,
                    activeBatchCount,
                    healthScore
            );
        }).toList();

        return ApiResponse.ok(payload, RequestIdFilter.resolveRequestId(httpRequest), clock.instant());
    }

    public record HospitalSummary(
            Long id,
            String hospitalCode,
            String name,
            String city,
            String state,
            boolean active
    ) {}

    public record HospitalOverview(
            Long id,
            String hospitalCode,
            String name,
            String city,
            String state,
            BigDecimal latitude,
            BigDecimal longitude,
            String contactPhone,
            String contactEmail,
            boolean active,
            long usableStockUnits,
            int criticalCount,
            int expiringSoonCount,
            int expiredCount,
            int activeBatchesCount,
            int healthScore
    ) {}
}
