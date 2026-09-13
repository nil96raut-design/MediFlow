package com.careflow.service;

import com.careflow.common.TenantContext;
import com.careflow.domain.Doctor;
import com.careflow.dto.SlotDto;
import com.careflow.repository.DoctorRepository;
import com.careflow.repository.SlotRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class SlotServiceTest {

    @Autowired
    private SlotService slotService;

    @Autowired
    private DoctorRepository doctorRepository;

    @Autowired
    private SlotRepository slotRepository;

    private UUID tenantId = UUID.randomUUID();
    private Doctor doctor;

    @BeforeEach
    public void setup() {
        TenantContext.setTenantId(tenantId);
        
        doctor = new Doctor();
        doctor.setTenantId(tenantId);
        doctor.setName("Dr. Test Smith");
        doctor.setSpecialty("Cardiology");
        doctor = doctorRepository.save(doctor);
    }

    @AfterEach
    public void teardown() {
        slotRepository.deleteAll();
        doctorRepository.deleteAll();
        TenantContext.clear();
    }

    @Test
    public void testGenerateSlots() {
        OffsetDateTime date = OffsetDateTime.of(2027, 10, 15, 0, 0, 0, 0, ZoneOffset.UTC);
        
        List<SlotDto> slots = slotService.generateSlots(doctor.getId(), date, 30);
        
        // 9 AM to 5 PM is 8 hours -> 16 slots of 30 mins
        assertEquals(16, slots.size());
        assertEquals(OffsetDateTime.of(2027, 10, 15, 9, 0, 0, 0, ZoneOffset.UTC), slots.get(0).getStartTime());
        assertEquals(OffsetDateTime.of(2027, 10, 15, 17, 0, 0, 0, ZoneOffset.UTC), slots.get(15).getEndTime());
    }

    @Test
    public void testGenerateSlots_AlreadyExists() {
        OffsetDateTime date = OffsetDateTime.of(2027, 10, 15, 0, 0, 0, 0, ZoneOffset.UTC);
        slotService.generateSlots(doctor.getId(), date, 30);
        
        assertThrows(IllegalStateException.class, () -> {
            slotService.generateSlots(doctor.getId(), date, 30);
        });
    }
}
