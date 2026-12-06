package com.mediflow.forecasting.repository;

import com.mediflow.forecasting.domain.DemandForecast;
import com.mediflow.forecasting.domain.ForecastConfidence;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DemandForecastRepository extends JpaRepository<DemandForecast, Long> {

    Optional<DemandForecast> findByHospitalIdAndMedicineIdAndForecastDate(
            Long hospitalId,
            Long medicineId,
            LocalDate forecastDate
    );

    @Query("""
            SELECT MAX(df.forecastDate) FROM DemandForecast df
            WHERE (:hospitalId IS NULL OR df.hospitalId = :hospitalId)
            """)
    Optional<LocalDate> findLatestForecastDate(@Param("hospitalId") Long hospitalId);

    @Query("""
            SELECT df FROM DemandForecast df
            WHERE df.forecastDate = :forecastDate
              AND (:hospitalId IS NULL OR df.hospitalId = :hospitalId)
              AND (:medicineId IS NULL OR df.medicineId = :medicineId)
              AND (:confidence IS NULL OR df.confidenceLevel = :confidence)
            ORDER BY df.predictedShortageQty DESC, df.daysOfCover ASC, df.id ASC
            """)
    List<DemandForecast> findForDateFiltered(
            @Param("forecastDate") LocalDate forecastDate,
            @Param("hospitalId") Long hospitalId,
            @Param("medicineId") Long medicineId,
            @Param("confidence") ForecastConfidence confidence
    );
}
