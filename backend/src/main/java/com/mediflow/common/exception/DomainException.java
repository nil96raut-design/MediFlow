package com.mediflow.common.exception;

import com.mediflow.common.web.ErrorResponse;

import java.util.List;

public class DomainException extends RuntimeException {

    private final ErrorCode errorCode;
    private final List<ErrorResponse.FieldIssue> details;

    public DomainException(ErrorCode errorCode, String message) {
        this(errorCode, message, List.of());
    }

    public DomainException(ErrorCode errorCode, String message, List<ErrorResponse.FieldIssue> details) {
        super(message);
        this.errorCode = errorCode;
        this.details = details == null ? List.of() : List.copyOf(details);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public List<ErrorResponse.FieldIssue> getDetails() {
        return details;
    }
}
