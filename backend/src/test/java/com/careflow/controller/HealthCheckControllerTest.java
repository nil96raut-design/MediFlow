package com.careflow.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-embedded")
class HealthCheckControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("GET /health/db returns 200 and UP status with database latency")
    void testDatabaseHealth() throws Exception {
        mockMvc.perform(get("/health/db"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.component").value("database"))
                .andExpect(jsonPath("$.details.database").exists());
    }

    @Test
    @DisplayName("GET /health/neo4j returns 200 and UP status for read-only projection")
    void testNeo4jHealth() throws Exception {
        mockMvc.perform(get("/health/neo4j"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.component").value("neo4j"))
                .andExpect(jsonPath("$.details.role").value("read-only projection & Git Ship Done ledger"));
    }

    @Test
    @DisplayName("GET /health/outbox returns 200 and UP status for transactional outbox")
    void testOutboxHealth() throws Exception {
        mockMvc.perform(get("/health/outbox"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.component").value("outbox"))
                .andExpect(jsonPath("$.details.status").value("LISTENING"));
    }

    @Test
    @DisplayName("GET /health/mock-providers returns 200 and UP status")
    void testMockProvidersHealth() throws Exception {
        mockMvc.perform(get("/health/mock-providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.component").value("mock-providers"));
    }

    @Test
    @DisplayName("GET /health/all returns unified health summary")
    void testUnifiedHealthSummary() throws Exception {
        mockMvc.perform(get("/health/all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallStatus").value("UP"))
                .andExpect(jsonPath("$.db.status").value("UP"))
                .andExpect(jsonPath("$.neo4j.status").value("UP"))
                .andExpect(jsonPath("$.outbox.status").value("UP"))
                .andExpect(jsonPath("$.mockProviders.status").value("UP"));
    }
}
