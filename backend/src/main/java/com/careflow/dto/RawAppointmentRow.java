package com.careflow.dto;

public record RawAppointmentRow(
        int rowNumber,
        String patientName,
        String phoneNumber,
        String email,
        String doctorName,
        String branchCode,
        String appointmentTime,
        String reason,
        String language
) {
}
