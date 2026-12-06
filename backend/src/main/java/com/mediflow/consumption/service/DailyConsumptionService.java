package com.mediflow.consumption.service;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.dto.ConsumptionDtos;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.service.InventoryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class DailyConsumptionService {

    private final DailyConsumptionRepository consumptionRepository;
    private final InventoryService inventoryService;
    private final HospitalRepository hospitalRepository;
    private final MedicineRepository medicineRepository;
    private final UserRepository userRepository;
    private final HospitalAccessGuard accessGuard;
    private final Clock clock;

    public DailyConsumptionService(
            DailyConsumptionRepository consumptionRepository,
            InventoryService inventoryService,
            HospitalRepository hospitalRepository,
            MedicineRepository medicineRepository,
            UserRepository userRepository,
            HospitalAccessGuard accessGuard,
            Clock clock
    ) {
        this.consumptionRepository = consumptionRepository;
        this.inventoryService = inventoryService;
        this.hospitalRepository = hospitalRepository;
        this.medicineRepository = medicineRepository;
        this.userRepository = userRepository;
        this.accessGuard = accessGuard;
        this.clock = clock;
    }

    @Transactional
    public ConsumptionDtos.RecordConsumptionResult recordDailyConsumption(
            ConsumptionDtos.RecordConsumptionRequest request
    ) {
        Long hospitalId = accessGuard.requireHospitalContext();
        MediFlowPrincipal principal = accessGuard.currentPrincipal();
        LocalDate today = LocalDate.now(clock);
        LocalDate effectiveDate = request.consumptionDate() != null ? request.consumptionDate() : today;

        if (effectiveDate.isAfter(today)) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Consumption date cannot be in the future."
            );
        }

        // Atomically validate usable non-expired stock, deduct FEFO batches with row locks, and write stock_movements
        InventoryDtos.StockOperationResponse stockResult = inventoryService.recordConsumption(
                new InventoryDtos.ConsumptionRequest(
                        request.medicineId(),
                        request.batchId(),
                        request.quantityConsumed(),
                        request.wardOrDepartment(),
                        request.notes()
                )
        );

        DailyConsumption record = new DailyConsumption();
        record.setHospitalId(hospitalId);
        record.setMedicineId(request.medicineId());
        record.setConsumptionDate(effectiveDate);
        record.setQuantityConsumed(request.quantityConsumed());
        record.setWardOrDepartment(request.wardOrDepartment() != null ? request.wardOrDepartment().trim() : null);
        record.setNotes(request.notes() != null ? request.notes().trim() : null);
        record.setRecordedBy(principal.userId());
        record.setCreatedAt(clock.instant());

        DailyConsumption saved = consumptionRepository.save(record);

        Hospital hospital = hospitalRepository.findById(hospitalId).orElse(null);
        Medicine medicine = medicineRepository.findById(request.medicineId()).orElse(null);
        User user = userRepository.findById(principal.userId()).orElse(null);

        return new ConsumptionDtos.RecordConsumptionResult(
                toDto(saved, hospital, medicine, user),
                stockResult.affectedBatches()
        );
    }

    @Transactional(readOnly = true)
    public List<ConsumptionDtos.DailyConsumptionResponse> listConsumptions(
            Long requestedHospitalId,
            Long medicineId,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        Long scopedHospitalId = accessGuard.resolveScopedHospitalId(requestedHospitalId);
        List<DailyConsumption> records = consumptionRepository.searchConsumptions(
                scopedHospitalId, medicineId, fromDate, toDate
        );
        if (records.isEmpty()) {
            return List.of();
        }

        Map<Long, Hospital> hospitals = hospitalRepository.findAllById(
                records.stream().map(DailyConsumption::getHospitalId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(Hospital::getId, Function.identity()));

        Map<Long, Medicine> medicines = medicineRepository.findAllById(
                records.stream().map(DailyConsumption::getMedicineId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(Medicine::getId, Function.identity()));

        Map<Long, User> users = userRepository.findAllById(
                records.stream().map(DailyConsumption::getRecordedBy).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(User::getId, Function.identity()));

        return records.stream()
                .map(dc -> toDto(
                        dc,
                        hospitals.get(dc.getHospitalId()),
                        medicines.get(dc.getMedicineId()),
                        users.get(dc.getRecordedBy())
                ))
                .toList();
    }

    private ConsumptionDtos.DailyConsumptionResponse toDto(
            DailyConsumption dc,
            Hospital hospital,
            Medicine medicine,
            User user
    ) {
        return new ConsumptionDtos.DailyConsumptionResponse(
                dc.getId(),
                dc.getHospitalId(),
                hospital != null ? hospital.getName() : "Hospital #" + dc.getHospitalId(),
                dc.getMedicineId(),
                medicine != null ? medicine.getMedicineCode() : "-",
                medicine != null
                        ? medicine.getGenericName() + " " + medicine.getStrength() + " (" + medicine.getDosageForm() + ")"
                        : "-",
                medicine != null ? medicine.getUnitOfMeasure() : "-",
                dc.getConsumptionDate(),
                dc.getQuantityConsumed(),
                dc.getWardOrDepartment(),
                dc.getNotes(),
                dc.getRecordedBy(),
                user != null ? user.getFullName() : "User #" + dc.getRecordedBy(),
                dc.getCreatedAt()
        );
    }
}
