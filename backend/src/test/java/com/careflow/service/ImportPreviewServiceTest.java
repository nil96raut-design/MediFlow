package com.careflow.service;

import com.careflow.dto.ImportPreviewResponse;
import com.careflow.dto.ImportRowEvaluation;
import com.careflow.dto.RawAppointmentRow;
import com.careflow.dto.ValidationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ImportPreviewServiceTest {

    private ImportPreviewService importPreviewService;

    @BeforeEach
    void setUp() {
        PhoneNormalizationService phoneService = new PhoneNormalizationService();
        DoctorMatchingService doctorService = new DoctorMatchingService();
        BranchResolutionService branchService = new BranchResolutionService();
        importPreviewService = new ImportPreviewService(phoneService, doctorService, branchService);
    }

    @Test
    @DisplayName("TC-IMPORT-001: Standard clean row with E.164 phone and Hindi language")
    void testStandardCleanRow() {
        RawAppointmentRow row = new RawAppointmentRow(
                1, "Aarav Patel", "+919876543210", "aarav@example.com",
                "Dr. Rajesh Verma", "MHC", "2026-09-15T09:00:00Z", "Cardiology Consultation", "hi"
        );

        ImportPreviewResponse response = importPreviewService.processRows(List.of(row), "test.csv");
        assertThat(response.validRows()).isEqualTo(1);
        assertThat(response.invalidRows()).isEqualTo(0);
        assertThat(response.duplicateRows()).isEqualTo(0);

        ImportRowEvaluation eval = response.evaluations().get(0);
        assertThat(eval.status()).isEqualTo(ValidationStatus.VALID);
        assertThat(eval.normalizedPhoneNumber()).isEqualTo("+919876543210");
        assertThat(eval.resolvedDoctorName()).isEqualTo("Dr. Rajesh Verma");
        assertThat(eval.branchCode()).isEqualTo("MHC");
    }

    @Test
    @DisplayName("TC-IMPORT-002: Phone normalization from national 10-digit format without +91")
    void testNational10DigitPhoneNormalization() {
        RawAppointmentRow row = new RawAppointmentRow(
                2, "Priya Sharma", "9876543211", "priya@example.com",
                "Dr. Rajesh Verma", "WSC", "2026-09-15T10:00:00Z", "Follow-up ECG", "en"
        );

        ImportPreviewResponse response = importPreviewService.processRows(List.of(row), "test.csv");
        ImportRowEvaluation eval = response.evaluations().get(0);

        assertThat(eval.status()).isEqualTo(ValidationStatus.VALID);
        assertThat(eval.normalizedPhoneNumber()).isEqualTo("+919876543211");
        assertThat(eval.branchCode()).isEqualTo("WSC");
    }

    @Test
    @DisplayName("TC-IMPORT-003: Phone normalization from formatted string with parentheses and dashes")
    void testFormattedPhoneNormalization() {
        RawAppointmentRow row = new RawAppointmentRow(
                3, "Sunita Deshmukh", "+91 (987) 654-3212", "sunita@example.com",
                "Dr. Rajesh Verma", "MHC", "2026-09-15T11:00:00Z", "Hypertension Review", "mr"
        );

        ImportPreviewResponse response = importPreviewService.processRows(List.of(row), "test.csv");
        ImportRowEvaluation eval = response.evaluations().get(0);

        assertThat(eval.status()).isEqualTo(ValidationStatus.VALID);
        assertThat(eval.normalizedPhoneNumber()).isEqualTo("+919876543212");
    }

    @Test
    @DisplayName("TC-IMPORT-004: Intra-batch slot collision detection")
    void testIntraBatchCollision() {
        RawAppointmentRow row1 = new RawAppointmentRow(
                1, "Aarav Patel", "+919876543210", "aarav@example.com",
                "Dr. Rajesh Verma", "MHC", "2026-09-15T09:00:00Z", "Routine Checkup", "en"
        );
        RawAppointmentRow row2 = new RawAppointmentRow(
                4, "Vikram Singh", "+919876543213", "vikram@example.com",
                "Dr. Rajesh Verma", "MHC", "2026-09-15T09:00:00Z", "Consultation", "en"
        );

        ImportPreviewResponse response = importPreviewService.processRows(List.of(row1, row2), "test.csv");
        assertThat(response.validRows()).isEqualTo(1);
        assertThat(response.duplicateRows()).isEqualTo(1);

        ImportRowEvaluation eval2 = response.evaluations().get(1);
        assertThat(eval2.status()).isEqualTo(ValidationStatus.DUPLICATE);
        assertThat(eval2.errors().get(0)).contains("Intra-batch collision");
        assertThat(eval2.errors().get(0)).contains("row #1");
    }

    @Test
    @DisplayName("TC-IMPORT-005: Invalid row with malformed phone number (< 10 digits)")
    void testMalformedPhoneNumber() {
        RawAppointmentRow row = new RawAppointmentRow(
                5, "Karan Mehta", "12345", "karan@example.com",
                "Dr. Rajesh Verma", "MHC", "2026-09-15T14:00:00Z", "Chest Discomfort", "gu"
        );

        ImportPreviewResponse response = importPreviewService.processRows(List.of(row), "test.csv");
        ImportRowEvaluation eval = response.evaluations().get(0);

        assertThat(eval.status()).isEqualTo(ValidationStatus.INVALID);
        assertThat(eval.errors().get(0)).contains("Invalid phone number format");
    }

    @Test
    @DisplayName("TC-IMPORT-006: Invalid row with missing patient name")
    void testMissingPatientName() {
        RawAppointmentRow row = new RawAppointmentRow(
                6, "", "+919876543215", "anon@example.com",
                "Dr. Rajesh Verma", "MHC", "2026-09-15T15:00:00Z", "General Consultation", "en"
        );

        ImportPreviewResponse response = importPreviewService.processRows(List.of(row), "test.csv");
        ImportRowEvaluation eval = response.evaluations().get(0);

        assertThat(eval.status()).isEqualTo(ValidationStatus.INVALID);
        assertThat(eval.errors().get(0)).contains("Patient name is mandatory");
    }

    @Test
    @DisplayName("TC-IMPORT-007: Doctor fuzzy alias matching without Dr. prefix")
    void testDoctorFuzzyMatching() {
        RawAppointmentRow row = new RawAppointmentRow(
                7, "Meera Sen", "+919876543216", "meera@example.com",
                "Rajesh Verma", "DCC", "2026-09-15T16:00:00Z", "Echocardiogram", "en"
        );

        ImportPreviewResponse response = importPreviewService.processRows(List.of(row), "test.csv");
        ImportRowEvaluation eval = response.evaluations().get(0);

        assertThat(eval.status()).isEqualTo(ValidationStatus.VALID);
        assertThat(eval.resolvedDoctorName()).isEqualTo("Dr. Rajesh Verma");
        assertThat(eval.branchCode()).isEqualTo("DCC");
    }

    @Test
    @DisplayName("CSV Error Report generation contains invalid rows only")
    void testErrorReportGeneration() throws IOException {
        RawAppointmentRow validRow = new RawAppointmentRow(
                1, "Valid Patient", "+919876543210", "v@example.com", "Dr. Rajesh Verma", "MHC", "2026-09-15T09:00:00Z", "Reason", "en"
        );
        RawAppointmentRow invalidRow = new RawAppointmentRow(
                2, "", "+919876543210", "inv@example.com", "Dr. Rajesh Verma", "MHC", "2026-09-15T10:00:00Z", "Reason", "en"
        );

        ImportPreviewResponse response = importPreviewService.processRows(List.of(validRow, invalidRow), "batch.csv");
        byte[] csvBytes = importPreviewService.generateErrorReportCsv(response.importJobId());

        assertThat(csvBytes).isNotNull();
        String csvContent = new String(csvBytes);
        assertThat(csvContent).contains("Patient name is mandatory");
        assertThat(csvContent).doesNotContain("Valid Patient");
    }
}
