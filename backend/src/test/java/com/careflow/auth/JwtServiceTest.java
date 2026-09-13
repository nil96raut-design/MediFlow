package com.careflow.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private JwtService jwtService;
    private final String secret = "careflow-ultra-secure-test-secret-key-that-is-at-least-256-bits-long!!";

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(secret, new com.fasterxml.jackson.databind.ObjectMapper());
    }

    @Test
    @DisplayName("Successfully generate token and validate claims")
    void testGenerateAndValidateToken() {
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UserPrincipal principal = new UserPrincipal(userId, "dr_smith", UserRole.DOCTOR, tenantId);

        String token = jwtService.generateToken(principal, 60);
        assertNotNull(token);
        assertFalse(token.isBlank());

        Optional<UserPrincipal> extractedOpt = jwtService.validateAndExtract(token);
        assertTrue(extractedOpt.isPresent());

        UserPrincipal extracted = extractedOpt.get();
        assertEquals(userId, extracted.userId());
        assertEquals("dr_smith", extracted.username());
        assertEquals(UserRole.DOCTOR, extracted.role());
        assertEquals(tenantId, extracted.tenantId());
    }

    @Test
    @DisplayName("Invalid or tampered token returns empty")
    void testInvalidTokenReturnsEmpty() {
        Optional<UserPrincipal> invalid = jwtService.validateAndExtract("invalid.bearer.token");
        assertTrue(invalid.isEmpty());

        Optional<UserPrincipal> empty = jwtService.validateAndExtract("");
        assertTrue(empty.isEmpty());

        Optional<UserPrincipal> nullToken = jwtService.validateAndExtract(null);
        assertTrue(nullToken.isEmpty());
    }
}
