package com.careflow.repository;

import com.careflow.domain.Slot;
import com.careflow.domain.SlotStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface SlotRepository extends JpaRepository<Slot, UUID> {
    
    @Query("SELECT s FROM Slot s WHERE s.doctor.id = :doctorId AND s.startTime >= :start AND s.endTime <= :end AND s.status = :status ORDER BY s.startTime ASC")
    List<Slot> findAvailableSlots(@Param("doctorId") UUID doctorId, 
                                  @Param("start") OffsetDateTime start, 
                                  @Param("end") OffsetDateTime end,
                                  @Param("status") SlotStatus status);

    List<Slot> findByDoctorIdAndStartTimeBetween(UUID doctorId, OffsetDateTime start, OffsetDateTime end);
}
