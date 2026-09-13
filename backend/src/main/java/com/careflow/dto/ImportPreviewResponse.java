package com.careflow.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ImportPreviewResponse(
        UUID importJobId,
        String filename,
        int totalRows,
        int validRows,
        int invalidRows,
        int duplicateRows,
        List<ImportRowEvaluation> evaluations,
        String errorReportUrl,
        Instant evaluatedAt,
        String mode // ALWAYS "PREVIEW_DRY_RUN (ZERO DB WRITES)"
) {
    public static ImportPreviewResponse of(
            UUID importJobId,
            String filename,
            List<ImportRowEvaluation> evaluations,
            String errorReportUrl
    ) {
        int total = evaluations.size();
        int valid = (int) evaluations.stream().filter(e -> e.status() == ValidationStatus.VALID).count();
        int invalid = (int) evaluations.stream().filter(e -> e.status() == ValidationStatus.INVALID).count();
        int duplicate = (int) evaluations.stream().filter(e -> e.status() == ValidationStatus.DUPLICATE).count();

        return new ImportPreviewResponse(
                importJobId,
                filename,
                total,
                valid,
                invalid,
                duplicate,
                evaluations,
                errorReportUrl,
                Instant.now(),
                "PREVIEW_DRY_RUN (ZERO DB WRITES)"
        );
    }
}
