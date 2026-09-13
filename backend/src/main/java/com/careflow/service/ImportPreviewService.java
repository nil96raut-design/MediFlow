package com.careflow.service;

import com.careflow.dto.ImportPreviewResponse;
import com.careflow.dto.ImportRowEvaluation;
import com.careflow.dto.RawAppointmentRow;
import com.careflow.dto.ValidationStatus;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service orchestrating the non-mutating preview dry-run intake for appointments.
 * Strictly in-memory: ZERO database writes or mutations occur.
 */
@Service
public class ImportPreviewService {

    private final PhoneNormalizationService phoneNormalizationService;
    private final DoctorMatchingService doctorMatchingService;
    private final BranchResolutionService branchResolutionService;

    // In-memory cache for preview jobs (TTL handled in-memory)
    private final Map<UUID, List<ImportRowEvaluation>> previewJobStore = new ConcurrentHashMap<>();

    public ImportPreviewService(PhoneNormalizationService phoneNormalizationService,
                                DoctorMatchingService doctorMatchingService,
                                BranchResolutionService branchResolutionService) {
        this.phoneNormalizationService = phoneNormalizationService;
        this.doctorMatchingService = doctorMatchingService;
        this.branchResolutionService = branchResolutionService;
    }

    /**
     * Executes non-mutating preview validation on a raw CSV stream.
     */
    public ImportPreviewResponse processCsvPreview(InputStream inputStream, String filename) throws IOException {
        List<RawAppointmentRow> rows = parseCsv(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        return processRows(rows, filename != null ? filename : "appointments_import.csv");
    }

    /**
     * Executes non-mutating preview validation on raw CSV text.
     */
    public ImportPreviewResponse processCsvStringPreview(String csvContent, String filename) throws IOException {
        List<RawAppointmentRow> rows = parseCsv(new StringReader(csvContent));
        return processRows(rows, filename != null ? filename : "direct_upload.csv");
    }

    /**
     * Processes in-memory list of rows according to validation rules.
     * ZERO database writes.
     */
    public ImportPreviewResponse processRows(List<RawAppointmentRow> rows, String filename) {
        UUID jobId = UUID.randomUUID();
        List<ImportRowEvaluation> evaluations = new ArrayList<>();

        // Map to detect intra-batch collision: key -> "doctorName|appointmentTime", value -> rowNumber
        Map<String, Integer> slotClaimMap = new HashMap<>();

        for (int i = 0; i < rows.size(); i++) {
            RawAppointmentRow raw = rows.get(i);
            int rowNum = raw.rowNumber() > 0 ? raw.rowNumber() : (i + 1);
            List<String> errors = new ArrayList<>();

            // 1. Mandatory Patient Name
            String patientName = raw.patientName() != null ? raw.patientName().trim() : "";
            if (patientName.isBlank()) {
                errors.add("Patient name is mandatory");
            }

            // 2. Phone Normalization (E.164)
            Optional<String> normalizedPhoneOpt = phoneNormalizationService.normalize(raw.phoneNumber());
            String normalizedPhone = normalizedPhoneOpt.orElse(null);
            if (normalizedPhoneOpt.isEmpty()) {
                errors.add("Invalid phone number format: must be at least 10 digits in E.164 standard");
            }

            // 3. Doctor Matching
            Optional<String> resolvedDoctorOpt = doctorMatchingService.matchDoctor(raw.doctorName());
            String resolvedDoctor = resolvedDoctorOpt.orElse(raw.doctorName() != null ? raw.doctorName().trim() : "Unknown Doctor");

            // 4. Branch Resolution
            String resolvedBranch = branchResolutionService.resolveBranch(raw.branchCode());

            // 5. Intra-batch Collision Check
            String appointmentTime = raw.appointmentTime() != null ? raw.appointmentTime().trim() : "";
            ValidationStatus status;

            if (errors.isEmpty() && !appointmentTime.isBlank()) {
                String slotKey = resolvedDoctor.toLowerCase() + "|" + appointmentTime;
                if (slotClaimMap.containsKey(slotKey)) {
                    int previousRow = slotClaimMap.get(slotKey);
                    status = ValidationStatus.DUPLICATE;
                    errors.add("Intra-batch collision: " + resolvedDoctor + " already booked at " + appointmentTime + " by row #" + previousRow);
                } else {
                    slotClaimMap.put(slotKey, rowNum);
                    status = ValidationStatus.VALID;
                }
            } else if (!errors.isEmpty()) {
                status = ValidationStatus.INVALID;
            } else {
                status = ValidationStatus.VALID;
            }

            evaluations.add(new ImportRowEvaluation(
                    rowNum,
                    patientName,
                    raw.phoneNumber(),
                    normalizedPhone,
                    raw.doctorName(),
                    resolvedDoctor,
                    resolvedBranch,
                    appointmentTime,
                    raw.reason(),
                    raw.language() != null ? raw.language() : "en",
                    status,
                    errors
            ));
        }

        previewJobStore.put(jobId, evaluations);
        String errorReportUrl = "/api/v1/appointments/import/" + jobId + "/error-report.csv";
        return ImportPreviewResponse.of(jobId, filename, evaluations, errorReportUrl);
    }

    /**
     * Generates RFC 4180 CSV error report for a specific preview job.
     */
    public byte[] generateErrorReportCsv(UUID jobId) throws IOException {
        List<ImportRowEvaluation> evaluations = previewJobStore.get(jobId);
        if (evaluations == null) {
            return null;
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (CSVPrinter printer = new CSVPrinter(new OutputStreamWriter(out, StandardCharsets.UTF_8),
                CSVFormat.DEFAULT.builder()
                        .setHeader("RowNumber", "PatientName", "RawPhone", "Doctor", "AppointmentTime", "Status", "Errors")
                        .build())) {

            for (ImportRowEvaluation eval : evaluations) {
                if (eval.status() != ValidationStatus.VALID) {
                    printer.printRecord(
                            eval.rowNumber(),
                            eval.patientName(),
                            eval.rawPhoneNumber(),
                            eval.resolvedDoctorName(),
                            eval.appointmentTime(),
                            eval.status().name(),
                            String.join("; ", eval.errors())
                    );
                }
            }
        }
        return out.toByteArray();
    }

    private List<RawAppointmentRow> parseCsv(Reader reader) throws IOException {
        List<RawAppointmentRow> rows = new ArrayList<>();
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreHeaderCase(true)
                .setTrim(true)
                .build();

        try (CSVParser parser = new CSVParser(reader, format)) {
            int rowNumber = 1;
            for (CSVRecord record : parser) {
                rows.add(new RawAppointmentRow(
                        rowNumber++,
                        getRecordValue(record, "patientName", "patient_name", "patient", "name"),
                        getRecordValue(record, "phoneNumber", "phone_number", "phone", "mobile"),
                        getRecordValue(record, "email"),
                        getRecordValue(record, "doctorName", "doctor_name", "doctor"),
                        getRecordValue(record, "branchCode", "branch_code", "branch"),
                        getRecordValue(record, "appointmentTime", "appointment_time", "time", "date"),
                        getRecordValue(record, "reason"),
                        getRecordValue(record, "language", "lang")
                ));
            }
        }
        return rows;
    }

    private String getRecordValue(CSVRecord record, String... possibleHeaders) {
        for (String header : possibleHeaders) {
            if (record.isMapped(header)) {
                String val = record.get(header);
                if (val != null && !val.isBlank()) {
                    return val.trim();
                }
            }
        }
        return "";
    }
}
