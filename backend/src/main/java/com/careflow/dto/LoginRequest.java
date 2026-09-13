package com.careflow.dto;

import com.careflow.auth.UserRole;
import java.util.UUID;

public record LoginRequest(
        String username,
        String password,
        UUID tenantId,
        UserRole role
) {
}
