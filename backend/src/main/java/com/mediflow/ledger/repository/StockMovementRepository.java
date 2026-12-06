package com.mediflow.ledger.repository;

import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

    @Query("""
            SELECT sm FROM StockMovement sm
            WHERE (:hospitalId IS NULL OR sm.hospitalId = :hospitalId)
              AND (:medicineId IS NULL OR sm.medicineId = :medicineId)
              AND (:batchId IS NULL OR sm.batchId = :batchId)
              AND (:movementType IS NULL OR sm.movementType = :movementType)
              AND (:fromTs IS NULL OR sm.createdAt >= :fromTs)
              AND (:toTs IS NULL OR sm.createdAt <= :toTs)
            ORDER BY sm.createdAt DESC, sm.id DESC
            """)
    List<StockMovement> searchMovements(
            @Param("hospitalId") Long hospitalId,
            @Param("medicineId") Long medicineId,
            @Param("batchId") Long batchId,
            @Param("movementType") MovementType movementType,
            @Param("fromTs") Instant fromTs,
            @Param("toTs") Instant toTs
    );

    List<StockMovement> findByBatchIdOrderByIdAsc(Long batchId);
}
