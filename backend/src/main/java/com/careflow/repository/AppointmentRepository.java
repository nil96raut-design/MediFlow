package com.careflow.repository;

import com.careflow.domain.Appointment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {
    List<Appointment> findAllByTenantId(UUID tenantId);
    Optional<Appointment> findByIdAndTenantId(UUID id, UUID tenantId);
    List<Appointment> findAllByTenantIdAndDoctorId(UUID tenantId, UUID doctorId);
    boolean existsByTenantIdAndDoctorIdAndAppointmentTime(UUID tenantId, UUID doctorId, Instant appointmentTime);
}
