package com.mediflow.transfer.repository;

import com.mediflow.transfer.domain.Transfer;
import com.mediflow.transfer.domain.TransferStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TransferRepository extends JpaRepository<Transfer, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Transfer t WHERE t.id = :id")
    Optional<Transfer> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Transfer t WHERE t.transferNumber = :transferNumber")
    Optional<Transfer> findByTransferNumberForUpdate(@Param("transferNumber") String transferNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Transfer t WHERE t.qrToken = :qrToken")
    Optional<Transfer> findByQrTokenForUpdate(@Param("qrToken") String qrToken);

    Optional<Transfer> findByQrToken(String qrToken);

    Optional<Transfer> findByTransferNumber(String transferNumber);

    Optional<Transfer> findByIdempotencyKey(String idempotencyKey);

    Optional<Transfer> findByDispatchIdempotencyKey(String dispatchIdempotencyKey);

    Optional<Transfer> findByRecommendationId(Long recommendationId);

    @Query("""
            SELECT t FROM Transfer t
            WHERE (:scopedHospitalId IS NULL
                   OR t.donorHospitalId = :scopedHospitalId
                   OR t.receiverHospitalId = :scopedHospitalId)
              AND (:status IS NULL OR t.status = :status)
              AND (:direction IS NULL
                   OR (:direction = 'INCOMING' AND (:scopedHospitalId IS NULL OR t.receiverHospitalId = :scopedHospitalId))
                   OR (:direction = 'OUTGOING' AND (:scopedHospitalId IS NULL OR t.donorHospitalId = :scopedHospitalId)))
            ORDER BY t.createdAt DESC, t.id DESC
            """)
    List<Transfer> searchTransfers(
            @Param("scopedHospitalId") Long scopedHospitalId,
            @Param("status") TransferStatus status,
            @Param("direction") String direction
    );

    @Query("""
            SELECT COUNT(t) FROM Transfer t
            WHERE (:scopedHospitalId IS NULL
                   OR t.donorHospitalId = :scopedHospitalId
                   OR t.receiverHospitalId = :scopedHospitalId)
              AND t.status IN (
                  com.mediflow.transfer.domain.TransferStatus.REQUESTED,
                  com.mediflow.transfer.domain.TransferStatus.APPROVED
              )
            """)
    long countPendingTransfers(@Param("scopedHospitalId") Long scopedHospitalId);
}
