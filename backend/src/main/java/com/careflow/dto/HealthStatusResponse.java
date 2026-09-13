package com.careflow.dto;

import java.time.Instant;
import java.util.Map;

public record HealthStatusResponse(
        String status,
        String component,
        Map<String, Object> details,
        Instant timestamp
) {
    public static HealthStatusResponse up(String component, Map<String, Object> details) {
        return new HealthStatusResponse("UP", component, details, Instant.now());
    }

    public static HealthStatusResponse down(String component, Map<String, Object> details) {
        return new HealthStatusResponse("DOWN", component, details, Instant.now());
    }
}
