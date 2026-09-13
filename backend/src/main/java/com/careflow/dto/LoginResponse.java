package com.careflow.dto;

import com.careflow.auth.UserRole;
import java.util.UUID;

public record LoginResponse(
        String token,
        String username,
        UserRole role,
        UUID tenantId,
        long expiresInSeconds
) {
}
