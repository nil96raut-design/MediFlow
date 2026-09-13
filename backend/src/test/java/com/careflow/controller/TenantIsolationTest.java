package com.careflow.controller;

import com.careflow.auth.JwtService;
import com.careflow.auth.UserPrincipal;
import com.careflow.auth.UserRole;
import com.careflow.domain.Clinic;
import com.careflow.domain.Doctor;
import com.careflow.dto.CreateClinicRequest;
import com.careflow.dto.CreateDoctorRequest;
import com.careflow.repository.ClinicRepository;
import com.careflow.repository.DoctorRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-embedded")
class TenantIsolationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ClinicRepository clinicRepository;

    @Autowired
    private DoctorRepository doctorRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID tenantA;
    private UUID tenantB;
    private String tokenA;
    private String tokenB;

    @BeforeEach
    void setUp() {
        clinicRepository.deleteAll();
        doctorRepository.deleteAll();

        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();

        tokenA = jwtService.generateToken(
                new UserPrincipal(UUID.randomUUID(), "tenant_a_admin", UserRole.CLINIC_ADMIN, tenantA), 60);
        tokenB = jwtService.generateToken(
                new UserPrincipal(UUID.randomUUID(), "tenant_b_admin", UserRole.CLINIC_ADMIN, tenantB), 60);
    }

    @Test
    @DisplayName("Tenant A can create clinic and list only its own clinics via X-Tenant-ID header")
    void testTenantIsolationWithHeader() throws Exception {
        // Seed Clinic A for Tenant A
        CreateClinicRequest clinicA = new CreateClinicRequest("Downtown Health", "DWT-01", "admin@downtown.com", "+14155550100");
        mockMvc.perform(post("/api/v1/clinics")
                        .header("X-Tenant-ID", tenantA.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clinicA)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Downtown Health"))
                .andExpect(jsonPath("$.tenantId").value(tenantA.toString()));

        // Seed Clinic B for Tenant B
        CreateClinicRequest clinicB = new CreateClinicRequest("Uptown Care", "UPT-02", "contact@uptown.com", "+14155550200");
        mockMvc.perform(post("/api/v1/clinics")
                        .header("X-Tenant-ID", tenantB.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clinicB)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Uptown Care"))
                .andExpect(jsonPath("$.tenantId").value(tenantB.toString()));

        // Verify Tenant A sees exactly 1 clinic
        mockMvc.perform(get("/api/v1/clinics")
                        .header("X-Tenant-ID", tenantA.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Downtown Health"))
                .andExpect(jsonPath("$[0].tenantId").value(tenantA.toString()));

        // Verify Tenant B sees exactly 1 clinic
        mockMvc.perform(get("/api/v1/clinics")
                        .header("X-Tenant-ID", tenantB.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Uptown Care"))
                .andExpect(jsonPath("$[0].tenantId").value(tenantB.toString()));
    }

    @Test
    @DisplayName("Tenant A cannot access Tenant B clinic by ID (returns 404 NOT_FOUND)")
    void testCrossTenantClinicAccessForbidden() throws Exception {
        Clinic clinicB = clinicRepository.save(
                new Clinic(tenantB, "Secret Clinic B", "SEC-B", "sec@b.org", "+15550000000"));

        // Tenant A attempts to fetch Clinic B
        mockMvc.perform(get("/api/v1/clinics/" + clinicB.getId())
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Clinic not found in caller tenant domain"));
    }

    @Test
    @DisplayName("Doctor isolation: Tenant A doctor is not visible to Tenant B")
    void testDoctorIsolation() throws Exception {
        // Create Doctor for Tenant A
        CreateDoctorRequest docA = new CreateDoctorRequest("Dr. Alice Smith", "Cardiology");
        mockMvc.perform(post("/api/v1/doctors")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(docA)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Dr. Alice Smith"))
                .andExpect(jsonPath("$.tenantId").value(tenantA.toString()));

        // Create Doctor for Tenant B
        CreateDoctorRequest docB = new CreateDoctorRequest("Dr. Bob Jones", "Dermatology");
        mockMvc.perform(post("/api/v1/doctors")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(docB)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Dr. Bob Jones"))
                .andExpect(jsonPath("$.tenantId").value(tenantB.toString()));

        // Tenant A only sees Doctor A
        mockMvc.perform(get("/api/v1/doctors")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Dr. Alice Smith"));

        // Tenant B only sees Doctor B
        mockMvc.perform(get("/api/v1/doctors")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Dr. Bob Jones"));
    }

    @Test
    @DisplayName("Requests without tenant credentials receive 401 UNAUTHORIZED")
    void testUnauthenticatedRequestsRejected() throws Exception {
        mockMvc.perform(get("/api/v1/clinics"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/doctors"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Adversarial: Different tenants can share same clinic code, but single tenant cannot duplicate")
    void testTenantCodeIsolationAndConflict() throws Exception {
        CreateClinicRequest reqA = new CreateClinicRequest("Main Branch", "MAIN", "a@a.com", "+100");
        CreateClinicRequest reqB = new CreateClinicRequest("Main Branch", "MAIN", "b@b.com", "+200");

        // Tenant A creates MAIN -> 201
        mockMvc.perform(post("/api/v1/clinics")
                        .header("X-Tenant-ID", tenantA.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqA)))
                .andExpect(status().isCreated());

        // Tenant B creates MAIN -> 201 (no collision across tenants)
        mockMvc.perform(post("/api/v1/clinics")
                        .header("X-Tenant-ID", tenantB.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqB)))
                .andExpect(status().isCreated());

        // Tenant A tries to create MAIN again -> 409 CONFLICT
        mockMvc.perform(post("/api/v1/clinics")
                        .header("X-Tenant-ID", tenantA.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reqA)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Adversarial: Tenant spoofing via header is blocked when valid JWT is present")
    void testJwtPrecedenceOverHeaderSpoofing() throws Exception {
        // tokenA is for tenantA. Malicious caller passes X-Tenant-ID with tenantB
        mockMvc.perform(get("/api/v1/clinics")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("X-Tenant-ID", tenantB.toString()))
                .andExpect(status().isOk());

        // Verify that only tenantA context was bound (not tenantB)
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("X-Tenant-ID", tenantB.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(tenantA.toString()));
    }

    @Test
    @DisplayName("Repository-level tenant filter guarantees strict database partition")
    void testRepositoryLevelIsolation() {
        clinicRepository.save(new Clinic(tenantA, "Clinic A", "A01", "a@a.com", "123"));
        clinicRepository.save(new Clinic(tenantB, "Clinic B", "B01", "b@b.com", "456"));

        assertEquals(2, clinicRepository.count());
        assertEquals(1, clinicRepository.findAllByTenantId(tenantA).size());
        assertEquals(1, clinicRepository.findAllByTenantId(tenantB).size());
        assertEquals("Clinic A", clinicRepository.findAllByTenantId(tenantA).get(0).getName());
        assertEquals("Clinic B", clinicRepository.findAllByTenantId(tenantB).get(0).getName());
    }
}
