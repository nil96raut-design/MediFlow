package com.careflow.dto;

import java.util.List;

public record ImportRowEvaluation(
        int rowNumber,
        String patientName,
        String rawPhoneNumber,
        String normalizedPhoneNumber,
        String rawDoctorName,
        String resolvedDoctorName,
        String branchCode,
        String appointmentTime,
        String reason,
        String language,
        ValidationStatus status,
        List<String> errors
) {
    public boolean isValid() {
        return status == ValidationStatus.VALID;
    }
}
