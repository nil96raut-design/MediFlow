package com.careflow.controller;

import com.careflow.domain.Appointment;
import com.careflow.dto.BookAppointmentRequest;
import com.careflow.dto.SlotDto;
import com.careflow.service.AppointmentService;
import com.careflow.service.SlotService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/appointments")
public class AppointmentController {

    private final AppointmentService appointmentService;
    private final SlotService slotService;

    public AppointmentController(AppointmentService appointmentService, SlotService slotService) {
        this.appointmentService = appointmentService;
        this.slotService = slotService;
    }

    @PostMapping("/slots/generate")
    public ResponseEntity<List<SlotDto>> generateSlots(
            @RequestParam UUID doctorId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime date,
            @RequestParam(defaultValue = "30") int durationMinutes) {
        return ResponseEntity.ok(slotService.generateSlots(doctorId, date, durationMinutes));
    }

    @GetMapping("/slots")
    public ResponseEntity<List<SlotDto>> getAvailableSlots(
            @RequestParam UUID doctorId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime end) {
        return ResponseEntity.ok(slotService.getAvailableSlots(doctorId, start, end));
    }

    @PostMapping("/book")
    public ResponseEntity<Appointment> bookAppointment(@RequestBody BookAppointmentRequest request) {
        Appointment appointment = appointmentService.bookAppointment(request);
        return ResponseEntity.ok(appointment);
    }
}
