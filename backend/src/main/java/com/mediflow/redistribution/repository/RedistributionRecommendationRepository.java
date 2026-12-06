package com.mediflow.redistribution.repository;

import com.mediflow.redistribution.domain.RecommendationStatus;
import com.mediflow.redistribution.domain.RedistributionRecommendation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RedistributionRecommendationRepository extends JpaRepository<RedistributionRecommendation, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM RedistributionRecommendation r WHERE r.id = :id")
    Optional<RedistributionRecommendation> findByIdForUpdate(@Param("id") Long id);

    List<RedistributionRecommendation> findByStatus(RecommendationStatus status);

    @Query("""
            SELECT r FROM RedistributionRecommendation r
            WHERE (:scopedHospitalId IS NULL
                   OR r.donorHospitalId = :scopedHospitalId
                   OR r.receiverHospitalId = :scopedHospitalId)
              AND (:status IS NULL OR r.status = :status)
              AND (r.status <> com.mediflow.redistribution.domain.RecommendationStatus.SUGGESTED OR r.expiresAt > :now)
            ORDER BY r.priorityScore DESC, r.distanceKm ASC, r.id ASC
            """)
    List<RedistributionRecommendation> searchRecommendations(
            @Param("scopedHospitalId") Long scopedHospitalId,
            @Param("status") RecommendationStatus status,
            @Param("now") Instant now
    );
}
