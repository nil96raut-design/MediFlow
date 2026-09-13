package com.careflow.service;

import com.careflow.common.TenantContext;
import com.careflow.domain.Appointment;
import com.careflow.domain.Slot;
import com.careflow.domain.SlotStatus;
import com.careflow.dto.BookAppointmentRequest;
import com.careflow.repository.AppointmentRepository;
import com.careflow.repository.SlotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AppointmentService {

    private final SlotRepository slotRepository;
    private final AppointmentRepository appointmentRepository;

    public AppointmentService(SlotRepository slotRepository, AppointmentRepository appointmentRepository) {
        this.slotRepository = slotRepository;
        this.appointmentRepository = appointmentRepository;
    }

    @Transactional
    public Appointment bookAppointment(BookAppointmentRequest request) {
        // 1. Fetch Slot
        Slot slot = slotRepository.findById(request.getSlotId())
                .orElseThrow(() -> new IllegalArgumentException("Slot not found"));

        // 2. Validate Tenant
        if (!slot.getTenantId().equals(TenantContext.requireTenantId())) {
            throw new IllegalStateException("Slot belongs to a different tenant");
        }

        // 3. Validate Availability
        if (slot.getStatus() != SlotStatus.AVAILABLE) {
            throw new IllegalStateException("Slot is already booked");
        }

        // 4. Update Slot Status (Optimistic Locking will catch concurrent modifications)
        slot.setStatus(SlotStatus.BOOKED);
        slotRepository.save(slot);

        // 5. Create Appointment
        Appointment appointment = new Appointment(
                TenantContext.requireTenantId(),
                request.getPatientId(),
                slot.getDoctor().getId(),
                request.getBranchCode(),
                slot.getStartTime().toInstant(),
                request.getReason(),
                slot.getId()
        );

        return appointmentRepository.save(appointment);
    }
}
