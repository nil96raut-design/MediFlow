package com.mediflow.ledger.service;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.dto.StockMovementDto;
import com.mediflow.ledger.repository.StockMovementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StockLedgerService {

    private final StockMovementRepository movementRepository;
    private final HospitalRepository hospitalRepository;
    private final MedicineRepository medicineRepository;
    private final InventoryBatchRepository batchRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public StockLedgerService(
            StockMovementRepository movementRepository,
            HospitalRepository hospitalRepository,
            MedicineRepository medicineRepository,
            InventoryBatchRepository batchRepository,
            UserRepository userRepository,
            Clock clock
    ) {
        this.movementRepository = movementRepository;
        this.hospitalRepository = hospitalRepository;
        this.medicineRepository = medicineRepository;
        this.batchRepository = batchRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public StockMovement recordMovement(
            InventoryBatch batch,
            MovementType movementType,
            int quantityDelta,
            int balanceAfter,
            String referenceType,
            Long referenceId,
            String referenceCode,
            Long performedBy,
            String notes
    ) {
        if (quantityDelta == 0) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Ledger quantity delta must be non-zero.");
        }
        if (balanceAfter < 0) {
            throw new DomainException(ErrorCode.INSUFFICIENT_USABLE_STOCK, "Ledger balance cannot become negative.");
        }

        StockMovement movement = new StockMovement();
        movement.setHospitalId(batch.getHospitalId());
        movement.setMedicineId(batch.getMedicineId());
        movement.setBatchId(batch.getId());
        movement.setMovementType(movementType);
        movement.setQuantityDelta(quantityDelta);
        movement.setBalanceAfter(balanceAfter);
        movement.setReferenceType(referenceType);
        movement.setReferenceId(referenceId);
        movement.setReferenceCode(referenceCode);
        movement.setPerformedBy(performedBy);
        movement.setNotes(notes);
        movement.setCreatedAt(clock.instant());
        return movementRepository.save(movement);
    }

    @Transactional(readOnly = true)
    public List<StockMovementDto> listMovements(
            Long scopedHospitalId,
            Long medicineId,
            Long batchId,
            MovementType movementType,
            Instant fromTs,
            Instant toTs
    ) {
        List<StockMovement> movements = movementRepository.searchMovements(
                scopedHospitalId, medicineId, batchId, movementType, fromTs, toTs
        );
        if (movements.isEmpty()) {
            return List.of();
        }

        Map<Long, Hospital> hospitals = hospitalRepository.findAllById(
                movements.stream().map(StockMovement::getHospitalId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(Hospital::getId, Function.identity()));

        Map<Long, Medicine> medicines = medicineRepository.findAllById(
                movements.stream().map(StockMovement::getMedicineId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(Medicine::getId, Function.identity()));

        Map<Long, InventoryBatch> batches = batchRepository.findAllById(
                movements.stream().map(StockMovement::getBatchId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(InventoryBatch::getId, Function.identity()));

        Map<Long, User> users = userRepository.findAllById(
                movements.stream().map(StockMovement::getPerformedBy).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(User::getId, Function.identity()));

        return movements.stream().map(sm -> {
            Hospital h = hospitals.get(sm.getHospitalId());
            Medicine m = medicines.get(sm.getMedicineId());
            InventoryBatch b = batches.get(sm.getBatchId());
            User u = users.get(sm.getPerformedBy());
            return new StockMovementDto(
                    sm.getId(),
                    sm.getHospitalId(),
                    h != null ? h.getName() : "Hospital #" + sm.getHospitalId(),
                    sm.getMedicineId(),
                    m != null ? m.getMedicineCode() : "-",
                    m != null ? m.getGenericName() + " " + m.getStrength() + " (" + m.getDosageForm() + ")" : "-",
                    sm.getBatchId(),
                    b != null ? b.getBatchNumber() : "-",
                    sm.getMovementType(),
                    sm.getQuantityDelta(),
                    sm.getBalanceAfter(),
                    sm.getReferenceType(),
                    sm.getReferenceId(),
                    sm.getReferenceCode(),
                    sm.getPerformedBy(),
                    u != null ? u.getFullName() : "User #" + sm.getPerformedBy(),
                    sm.getNotes(),
                    sm.getCreatedAt()
            );
        }).toList();
    }
}
