package com.careflow.common;

import java.util.Optional;
import java.util.UUID;

/**
 * Thread-local context holder for active tenant isolation.
 * Guarantees zero thread bleeding by providing clear() on request completion.
 */
public final class TenantContext {

    private static final ThreadLocal<UUID> CURRENT_TENANT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void setTenantId(UUID tenantId) {
        CURRENT_TENANT.set(tenantId);
    }

    public static Optional<UUID> getTenantId() {
        return Optional.ofNullable(CURRENT_TENANT.get());
    }

    public static UUID requireTenantId() {
        return getTenantId().orElseThrow(() -> 
                new IllegalStateException("No active tenant context bound to the current thread"));
    }

    public static void clear() {
        CURRENT_TENANT.remove();
    }
}
