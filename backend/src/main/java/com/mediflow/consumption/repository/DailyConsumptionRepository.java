package com.mediflow.consumption.repository;

import com.mediflow.consumption.domain.DailyConsumption;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface DailyConsumptionRepository extends JpaRepository<DailyConsumption, Long> {

    @Query("""
            SELECT dc FROM DailyConsumption dc
            WHERE (:hospitalId IS NULL OR dc.hospitalId = :hospitalId)
              AND (:medicineId IS NULL OR dc.medicineId = :medicineId)
              AND (:fromDate IS NULL OR dc.consumptionDate >= :fromDate)
              AND (:toDate IS NULL OR dc.consumptionDate <= :toDate)
            ORDER BY dc.consumptionDate DESC, dc.id DESC
            """)
    List<DailyConsumption> searchConsumptions(
            @Param("hospitalId") Long hospitalId,
            @Param("medicineId") Long medicineId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    @Query("""
            SELECT dc FROM DailyConsumption dc
            WHERE dc.hospitalId = :hospitalId
              AND dc.medicineId = :medicineId
              AND dc.consumptionDate >= :fromDate
              AND dc.consumptionDate <= :toDate
            """)
    List<DailyConsumption> findForHospitalMedicineWindow(
            @Param("hospitalId") Long hospitalId,
            @Param("medicineId") Long medicineId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );
}
