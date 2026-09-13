package com.careflow.controller;

import com.careflow.dto.ImportPreviewResponse;
import com.careflow.dto.RawAppointmentRow;
import com.careflow.service.ImportPreviewService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST controller for appointment intake preview operations.
 * Strictly non-mutating: ZERO database writes or mutations occur here.
 */
@RestController
@RequestMapping("/api/v1/appointments/import")
@CrossOrigin(origins = "*")
public class ImportPreviewController {

    private final ImportPreviewService importPreviewService;

    public ImportPreviewController(ImportPreviewService importPreviewService) {
        this.importPreviewService = importPreviewService;
    }

    /**
     * Preview endpoint via Multipart CSV file upload.
     */
    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportPreviewResponse> previewUpload(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        ImportPreviewResponse response = importPreviewService.processCsvPreview(file.getInputStream(), file.getOriginalFilename());
        return ResponseEntity.ok(response);
    }

    /**
     * Preview endpoint via raw CSV text body.
     */
    @PostMapping(value = "/preview", consumes = {"text/csv", "text/plain"})
    public ResponseEntity<ImportPreviewResponse> previewCsvText(@RequestBody String csvContent) throws IOException {
        if (csvContent == null || csvContent.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        ImportPreviewResponse response = importPreviewService.processCsvStringPreview(csvContent, "direct_upload.csv");
        return ResponseEntity.ok(response);
    }

    /**
     * Preview endpoint via JSON array of appointment rows (used for automated test dataset evaluation).
     */
    @PostMapping(value = "/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ImportPreviewResponse> previewJson(@RequestBody List<RawAppointmentRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        ImportPreviewResponse response = importPreviewService.processRows(rows, "dataset_batch.json");
        return ResponseEntity.ok(response);
    }

    /**
     * Downloads RFC 4180 CSV error report for a specific preview job.
     */
    @GetMapping(value = "/{jobId}/error-report.csv", produces = "text/csv")
    public ResponseEntity<byte[]> downloadErrorReport(@PathVariable UUID jobId) throws IOException {
        byte[] csvData = importPreviewService.generateErrorReportCsv(jobId);
        if (csvData == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"error-report-" + jobId + ".csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csvData);
    }

    /**
     * Guarded Commit Endpoint: strictly locked during preview phase.
     */
    @PostMapping(value = "/commit")
    public ResponseEntity<?> commitImport(@RequestBody(required = false) Map<String, Object> payload) {
        return ResponseEntity.status(HttpStatus.LOCKED).body(Map.of(
                "status", "LOCKED_PREVIEW_MODE",
                "message", "Database commit is locked in Phase 1 Preview mode. Commit requires Phase 5 DB migration & human sign-off on research/import-engine/questions.md",
                "phaseGate", "Phase-5-Commit-Approval-Required",
                "persistentDbWrites", 0
        ));
    }
}
