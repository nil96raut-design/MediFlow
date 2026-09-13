package com.careflow.service;

import com.careflow.common.TenantContext;
import com.careflow.domain.Doctor;
import com.careflow.domain.Slot;
import com.careflow.domain.SlotStatus;
import com.careflow.dto.SlotDto;
import com.careflow.repository.DoctorRepository;
import com.careflow.repository.SlotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class SlotService {

    private final SlotRepository slotRepository;
    private final DoctorRepository doctorRepository;

    public SlotService(SlotRepository slotRepository, DoctorRepository doctorRepository) {
        this.slotRepository = slotRepository;
        this.doctorRepository = doctorRepository;
    }

    @Transactional
    public List<SlotDto> generateSlots(UUID doctorId, OffsetDateTime date, int slotDurationMinutes) {
        Doctor doctor = doctorRepository.findById(doctorId)
                .orElseThrow(() -> new IllegalArgumentException("Doctor not found"));

        OffsetDateTime startOfDay = date.truncatedTo(ChronoUnit.DAYS);
        OffsetDateTime endOfDay = startOfDay.plusDays(1);
        
        // Typical clinic hours 09:00 to 17:00
        OffsetDateTime workStart = startOfDay.withHour(9).withMinute(0).withSecond(0);
        OffsetDateTime workEnd = startOfDay.withHour(17).withMinute(0).withSecond(0);

        List<Slot> existingSlots = slotRepository.findByDoctorIdAndStartTimeBetween(doctorId, startOfDay, endOfDay);
        if (!existingSlots.isEmpty()) {
            throw new IllegalStateException("Slots already generated for this date");
        }

        List<Slot> newSlots = new ArrayList<>();
        OffsetDateTime currentTime = workStart;

        while (currentTime.plusMinutes(slotDurationMinutes).compareTo(workEnd) <= 0) {
            Slot slot = new Slot();
            slot.setTenantId(TenantContext.requireTenantId());
            slot.setDoctor(doctor);
            slot.setStartTime(currentTime);
            slot.setEndTime(currentTime.plusMinutes(slotDurationMinutes));
            slot.setStatus(SlotStatus.AVAILABLE);
            
            newSlots.add(slot);
            currentTime = currentTime.plusMinutes(slotDurationMinutes);
        }

        List<Slot> savedSlots = slotRepository.saveAll(newSlots);
        return savedSlots.stream().map(this::toDto).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<SlotDto> getAvailableSlots(UUID doctorId, OffsetDateTime start, OffsetDateTime end) {
        List<Slot> slots = slotRepository.findAvailableSlots(doctorId, start, end, SlotStatus.AVAILABLE);
        return slots.stream().map(this::toDto).collect(Collectors.toList());
    }

    private SlotDto toDto(Slot slot) {
        return new SlotDto(slot.getId(), slot.getDoctor().getId(), slot.getStartTime(), slot.getEndTime(), slot.getStatus());
    }
}
