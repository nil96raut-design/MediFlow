package com.mediflow.common.web;

import java.time.Instant;

public record ApiResponse<T>(
        T data,
        String requestId,
        Instant timestamp
) {
    public static <T> ApiResponse<T> ok(T data, String requestId, Instant timestamp) {
        return new ApiResponse<>(data, requestId, timestamp);
    }
}
