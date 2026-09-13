package com.careflow.auth;

import java.util.UUID;

public record UserPrincipal(
        UUID userId,
        String username,
        UserRole role,
        UUID tenantId
) {
}
