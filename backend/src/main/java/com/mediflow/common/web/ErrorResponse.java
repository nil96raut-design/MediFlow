package com.mediflow.common.web;

import java.time.Instant;
import java.util.List;

public record ErrorResponse(ErrorBody error) {

    public record ErrorBody(
            String code,
            String message,
            List<FieldIssue> details,
            String requestId,
            Instant timestamp
    ) {}

    public record FieldIssue(String field, String issue) {}

    public static ErrorResponse of(
            String code,
            String message,
            List<FieldIssue> details,
            String requestId,
            Instant timestamp
    ) {
        return new ErrorResponse(new ErrorBody(code, message, details, requestId, timestamp));
    }
}
