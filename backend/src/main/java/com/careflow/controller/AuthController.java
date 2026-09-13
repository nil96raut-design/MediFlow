 package com.careflow.controller;

import com.careflow.auth.JwtService;
import com.careflow.auth.UserPrincipal;
import com.careflow.auth.UserRole;
import com.careflow.common.TenantContext;
import com.careflow.common.TenantFilter;
import com.careflow.dto.LoginRequest;
import com.careflow.dto.LoginResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
@CrossOrigin(origins = "*")
public class AuthController {

    private final JwtService jwtService;

    public AuthController(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@RequestBody LoginRequest request) {
        if (request.username() == null || request.username().isBlank()) {
            return ResponseEntity.badRequest().build();
        }

        UUID tenantId = request.tenantId() != null ? request.tenantId() : UUID.randomUUID();
        UserRole role = request.role() != null ? request.role() : UserRole.RECEPTIONIST;
        UUID userId = UUID.randomUUID();

        UserPrincipal principal = new UserPrincipal(userId, request.username().trim(), role, tenantId);
        long expirationMinutes = 60 * 24; // 24 hours
        String token = jwtService.generateToken(principal, expirationMinutes);

        return ResponseEntity.ok(new LoginResponse(
                token,
                principal.username(),
                principal.role(),
                principal.tenantId(),
                expirationMinutes * 60
        ));
    }

    @GetMapping("/me")
    public ResponseEntity<?> getCurrentUser(HttpServletRequest request) {
        UserPrincipal principal = (UserPrincipal) request.getAttribute(TenantFilter.PRINCIPAL_ATTR);
        if (principal == null) {
            // Check if tenant was passed via header
            if (TenantContext.getTenantId().isPresent()) {
                return ResponseEntity.ok(Map.of(
                        "authenticated", false,
                        "tenantId", TenantContext.getTenantId().get(),
                        "mode", "HEADER_TENANT_ONLY"
                ));
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }

        return ResponseEntity.ok(Map.of(
                "authenticated", true,
                "userId", principal.userId(),
                "username", principal.username(),
                "role", principal.role(),
                "tenantId", principal.tenantId()
        ));
    }
}
