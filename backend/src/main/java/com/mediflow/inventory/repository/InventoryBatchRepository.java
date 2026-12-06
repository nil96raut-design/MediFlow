package com.mediflow.inventory.repository;

import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface InventoryBatchRepository extends JpaRepository<InventoryBatch, Long> {

    boolean existsByHospitalIdAndMedicineIdAndBatchNumberIgnoreCase(
            Long hospitalId,
            Long medicineId,
            String batchNumber
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM InventoryBatch b
            WHERE b.id = :id
            """)
    Optional<InventoryBatch> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM InventoryBatch b
            WHERE b.hospitalId = :hospitalId
              AND b.medicineId = :medicineId
              AND LOWER(b.batchNumber) = LOWER(:batchNumber)
            """)
    Optional<InventoryBatch> findByHospitalMedicineAndBatchForUpdate(
            @Param("hospitalId") Long hospitalId,
            @Param("medicineId") Long medicineId,
            @Param("batchNumber") String batchNumber
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM InventoryBatch b
            WHERE b.hospitalId = :hospitalId
              AND b.medicineId = :medicineId
              AND b.status = :status
              AND b.quantityOnHand > 0
              AND b.expiryDate > :today
            ORDER BY b.expiryDate ASC, b.id ASC
            """)
    List<InventoryBatch> findUsableBatchesFefoForUpdate(
            @Param("hospitalId") Long hospitalId,
            @Param("medicineId") Long medicineId,
            @Param("status") BatchStatus status,
            @Param("today") LocalDate today
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM InventoryBatch b
            WHERE b.hospitalId = :hospitalId
              AND b.medicineId = :medicineId
              AND b.status = :status
              AND b.quantityOnHand > 0
              AND b.expiryDate > :minExpiryDate
            ORDER BY b.expiryDate ASC, b.id ASC
            """)
    List<InventoryBatch> findEligibleBatchesFefoForUpdate(
            @Param("hospitalId") Long hospitalId,
            @Param("medicineId") Long medicineId,
            @Param("status") BatchStatus status,
            @Param("minExpiryDate") LocalDate minExpiryDate
    );

    @Query("""
            SELECT b FROM InventoryBatch b
            WHERE (:hospitalId IS NULL OR b.hospitalId = :hospitalId)
              AND (:medicineId IS NULL OR b.medicineId = :medicineId)
              AND (:status IS NULL OR b.status = :status)
              AND (:expiryCutoff IS NULL OR (b.expiryDate > :today AND b.expiryDate <= :expiryCutoff AND b.quantityOnHand > 0))
            ORDER BY b.expiryDate ASC, b.id ASC
            """)
    List<InventoryBatch> searchBatches(
            @Param("hospitalId") Long hospitalId,
            @Param("medicineId") Long medicineId,
            @Param("status") BatchStatus status,
            @Param("today") LocalDate today,
            @Param("expiryCutoff") LocalDate expiryCutoff
    );
}
