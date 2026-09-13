package com.careflow.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-embedded")
class ImportPreviewControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("POST /preview with CSV string parses and returns evaluation matrix without DB writes")
    void testPreviewCsvString() throws Exception {
        String csv = """
                patientName,phoneNumber,doctorName,branchCode,appointmentTime,reason,language
                Aarav Patel,+919876543210,Dr. Rajesh Verma,MHC,2026-09-15T09:00:00Z,Cardiology,hi
                Priya Sharma,9876543211,Dr. Rajesh Verma,WSC,2026-09-15T10:00:00Z,ECG,en
                ,9876543212,Dr. Rajesh Verma,MHC,2026-09-15T11:00:00Z,Followup,en
                """;

        mockMvc.perform(post("/api/v1/appointments/import/preview")
                        .contentType("text/csv")
                        .content(csv))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(3))
                .andExpect(jsonPath("$.validRows").value(2))
                .andExpect(jsonPath("$.invalidRows").value(1))
                .andExpect(jsonPath("$.mode").value("PREVIEW_DRY_RUN (ZERO DB WRITES)"))
                .andExpect(jsonPath("$.evaluations[0].normalizedPhoneNumber").value("+919876543210"))
                .andExpect(jsonPath("$.evaluations[1].normalizedPhoneNumber").value("+919876543211"))
                .andExpect(jsonPath("$.evaluations[2].status").value("INVALID"));
    }

    @Test
    @DisplayName("POST /commit returns HTTP 423 LOCKED in preview phase")
    void testCommitEndpointIsGuarded() throws Exception {
        mockMvc.perform(post("/api/v1/appointments/import/commit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.status").value("LOCKED_PREVIEW_MODE"))
                .andExpect(jsonPath("$.persistentDbWrites").value(0))
                .andExpect(jsonPath("$.phaseGate").value("Phase-5-Commit-Approval-Required"));
    }

    @Test
    @DisplayName("GET /{jobId}/error-report.csv returns 404 for unknown job")
    void testErrorReportNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/appointments/import/00000000-0000-0000-0000-000000000000/error-report.csv"))
                .andExpect(status().isNotFound());
    }
}
