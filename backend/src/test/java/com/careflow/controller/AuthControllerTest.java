package com.careflow.controller;

import com.careflow.auth.JwtService;
import com.careflow.auth.UserPrincipal;
import com.careflow.auth.UserRole;
import com.careflow.dto.LoginRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-embedded")
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("POST /api/v1/auth/login generates valid JWT and returns user details")
    void testLoginSuccess() throws Exception {
        UUID tenantId = UUID.randomUUID();
        LoginRequest request = new LoginRequest("nurse_jane", "password123", tenantId, UserRole.RECEPTIONIST);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.username").value("nurse_jane"))
                .andExpect(jsonPath("$.role").value("RECEPTIONIST"))
                .andExpect(jsonPath("$.tenantId").value(tenantId.toString()));
    }

    @Test
    @DisplayName("POST /api/v1/auth/login returns 400 when username is blank")
    void testLoginBlankUsername() throws Exception {
        LoginRequest request = new LoginRequest("", "password123", UUID.randomUUID(), UserRole.STAFF);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/auth/me returns authenticated principal from JWT Bearer token")
    void testGetMeWithJwt() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UserPrincipal principal = new UserPrincipal(userId, "admin_user", UserRole.CLINIC_ADMIN, tenantId);
        String token = jwtService.generateToken(principal, 60);

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.username").value("admin_user"))
                .andExpect(jsonPath("$.role").value("CLINIC_ADMIN"))
                .andExpect(jsonPath("$.tenantId").value(tenantId.toString()));
    }

    @Test
    @DisplayName("GET /api/v1/auth/me returns HEADER_TENANT_ONLY mode when X-Tenant-ID header passed")
    void testGetMeWithTenantHeader() throws Exception {
        UUID tenantId = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("X-Tenant-ID", tenantId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andExpect(jsonPath("$.mode").value("HEADER_TENANT_ONLY"))
                .andExpect(jsonPath("$.tenantId").value(tenantId.toString()));
    }

    @Test
    @DisplayName("GET /api/v1/auth/me returns 401 UNAUTHORIZED when no credentials passed")
    void testGetMeUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Not authenticated"));
    }
}
