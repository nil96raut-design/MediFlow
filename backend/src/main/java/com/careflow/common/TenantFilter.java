package com.careflow.common;

import com.careflow.auth.JwtService;
import com.careflow.auth.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * Filter that intercepts incoming HTTP requests to resolve and bind the active tenant ID
 * to TenantContext. Supports JWT Bearer tokens or explicit X-Tenant-ID headers.
 * Guarantees context cleanup in a finally block.
 */
@Component
@Order(1)
public class TenantFilter extends OncePerRequestFilter {

    public static final String TENANT_HEADER = "X-Tenant-ID";
    public static final String PRINCIPAL_ATTR = "CAREFLOW_USER_PRINCIPAL";

    private final JwtService jwtService;

    public TenantFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            // 1. Try resolving tenant from JWT Bearer token
            String authHeader = request.getHeader("Authorization");
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                String token = authHeader.substring(7);
                Optional<UserPrincipal> principalOpt = jwtService.validateAndExtract(token);
                if (principalOpt.isPresent()) {
                    UserPrincipal principal = principalOpt.get();
                    TenantContext.setTenantId(principal.tenantId());
                    request.setAttribute(PRINCIPAL_ATTR, principal);
                }
            }

            // 2. Fallback to explicit X-Tenant-ID header if not set by JWT
            if (TenantContext.getTenantId().isEmpty()) {
                String tenantHeader = request.getHeader(TENANT_HEADER);
                if (tenantHeader != null && !tenantHeader.isBlank()) {
                    try {
                        UUID tenantId = UUID.fromString(tenantHeader.trim());
                        TenantContext.setTenantId(tenantId);
                    } catch (IllegalArgumentException ignored) {
                        // Invalid UUID format ignored
                    }
                }
            }

            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}
