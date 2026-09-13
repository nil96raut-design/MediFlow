package com.careflow.service;

import com.careflow.common.TenantContext;
import com.careflow.domain.*;
import com.careflow.dto.BookAppointmentRequest;
import com.careflow.repository.AppointmentRepository;
import com.careflow.repository.DoctorRepository;
import com.careflow.repository.PatientRepository;
import com.careflow.repository.SlotRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
public class AppointmentEngineConcurrentTest {

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private SlotRepository slotRepository;

    @Autowired
    private DoctorRepository doctorRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private AppointmentRepository appointmentRepository;
    
    @Autowired
    private TransactionTemplate transactionTemplate;

    private UUID tenantId = UUID.randomUUID();
    private Doctor doctor;
    private Patient patient;
    private Slot slot;

    @BeforeEach
    public void setup() {
        TenantContext.setTenantId(tenantId);
        
        doctor = new Doctor();
        doctor.setTenantId(tenantId);
        doctor.setName("Dr. Concurrent");
        doctor.setSpecialty("General");
        doctor = doctorRepository.save(doctor);

        patient = new Patient();
        patient.setTenantId(tenantId);
        patient.setFirstName("John");
        patient.setPhone("+15550000000");
        patient = patientRepository.save(patient);

        slot = new Slot();
        slot.setTenantId(tenantId);
        slot.setDoctor(doctor);
        slot.setStartTime(OffsetDateTime.of(2027, 10, 15, 9, 0, 0, 0, ZoneOffset.UTC));
        slot.setEndTime(OffsetDateTime.of(2027, 10, 15, 9, 30, 0, 0, ZoneOffset.UTC));
        slot.setStatus(SlotStatus.AVAILABLE);
        slot = slotRepository.save(slot);
        
        TenantContext.clear();
    }

    @AfterEach
    public void teardown() {
        TenantContext.setTenantId(tenantId);
        appointmentRepository.deleteAll();
        slotRepository.deleteAll();
        patientRepository.deleteAll();
        doctorRepository.deleteAll();
        TenantContext.clear();
    }

    @Test
    public void testConcurrentBooking() throws InterruptedException {
        int numberOfThreads = 10;
        ExecutorService executorService = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch latch = new CountDownLatch(numberOfThreads);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger optimisticLockFailureCount = new AtomicInteger(0);
        AtomicInteger alreadyBookedFailureCount = new AtomicInteger(0);

        for (int i = 0; i < numberOfThreads; i++) {
            executorService.execute(() -> {
                // Each thread sets its own tenant context
                TenantContext.setTenantId(tenantId);
                try {
                    BookAppointmentRequest request = new BookAppointmentRequest();
                    request.setSlotId(slot.getId());
                    request.setPatientId(patient.getId());
                    request.setBranchCode("B001");
                    request.setReason("Checkup");

                    appointmentService.bookAppointment(request);
                    successCount.incrementAndGet();
                } catch (ObjectOptimisticLockingFailureException e) {
                    optimisticLockFailureCount.incrementAndGet();
                } catch (IllegalStateException e) {
                    if (e.getMessage().equals("Slot is already booked")) {
                        alreadyBookedFailureCount.incrementAndGet();
                    }
                } finally {
                    TenantContext.clear();
                    latch.countDown();
                }
            });
        }

        latch.await();
        executorService.shutdown();

        // Exactly one should succeed
        assertEquals(1, successCount.get());
        
        // The remaining 9 should fail due to either optimistic locking or "Slot already booked" exception
        // depending on exactly when the transaction interleaves and commits.
        assertEquals(9, optimisticLockFailureCount.get() + alreadyBookedFailureCount.get());

        // Verify database state directly
        TenantContext.setTenantId(tenantId);
        long appointmentCount = appointmentRepository.count();
        assertEquals(1, appointmentCount);
        
        Slot updatedSlot = slotRepository.findById(slot.getId()).get();
        assertEquals(SlotStatus.BOOKED, updatedSlot.getStatus());
        assertEquals(1, updatedSlot.getVersion()); // version incremented once
        TenantContext.clear();
    }
}
