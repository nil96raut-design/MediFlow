package com.mediflow.common.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED),
    HOSPITAL_ACCESS_DENIED(HttpStatus.FORBIDDEN),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND),
    DUPLICATE_TRANSFER_OPERATION(HttpStatus.CONFLICT),
    QR_ALREADY_VERIFIED(HttpStatus.CONFLICT),
    DUPLICATE_RESOURCE(HttpStatus.CONFLICT),
    INSUFFICIENT_USABLE_STOCK(HttpStatus.UNPROCESSABLE_ENTITY),
    SAFETY_STOCK_VIOLATION(HttpStatus.UNPROCESSABLE_ENTITY),
    EXPIRED_BATCH_PROHIBITED(HttpStatus.UNPROCESSABLE_ENTITY),
    INVALID_BATCH_DATES(HttpStatus.UNPROCESSABLE_ENTITY),
    QR_SIGNATURE_INVALID(HttpStatus.UNPROCESSABLE_ENTITY),
    INVALID_STATE_TRANSITION(HttpStatus.UNPROCESSABLE_ENTITY),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
