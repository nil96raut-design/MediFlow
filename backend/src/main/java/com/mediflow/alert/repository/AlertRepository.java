package com.mediflow.alert.repository;

import com.mediflow.alert.domain.Alert;
import com.mediflow.alert.domain.AlertSeverity;
import com.mediflow.alert.domain.AlertStatus;
import com.mediflow.alert.domain.AlertType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AlertRepository extends JpaRepository<Alert, Long> {

    Optional<Alert> findFirstByDedupKeyAndStatusIn(String dedupKey, Collection<AlertStatus> statuses);

    List<Alert> findByStatusIn(Collection<AlertStatus> statuses);

    long countByStatusAndHospitalId(AlertStatus status, Long hospitalId);

    long countByStatus(AlertStatus status);

    @Query("""
            SELECT a FROM Alert a
            WHERE (:hospitalId IS NULL OR a.hospitalId = :hospitalId)
              AND (:status IS NULL OR a.status = :status)
              AND (:severity IS NULL OR a.severity = :severity)
              AND (:alertType IS NULL OR a.alertType = :alertType)
            ORDER BY CASE a.status WHEN 'OPEN' THEN 0 WHEN 'ACKNOWLEDGED' THEN 1 ELSE 2 END,
                     CASE a.severity WHEN 'CRITICAL' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END,
                     a.updatedAt DESC
            """)
    List<Alert> searchAlerts(
            @Param("hospitalId") Long hospitalId,
            @Param("status") AlertStatus status,
            @Param("severity") AlertSeverity severity,
            @Param("alertType") AlertType alertType
    );
}
