package com.mediflow.common.exception;

import com.mediflow.common.web.ErrorResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(GlobalExceptionHandlerTest.ProbeController.class)
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @WithMockUser(roles = "PHARMACIST")
    void domainExceptionReturnsStandardUnprocessableEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/test-probe/safety-stock"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("SAFETY_STOCK_VIOLATION"))
                .andExpect(jsonPath("$.error.details[0].field").value("requestedQty"))
                .andExpect(jsonPath("$.error.requestId").isNotEmpty());
    }

    @Test
    @WithMockUser(roles = "PHARMACIST")
    void invalidDtoPayloadReturnsBadRequestValidationEnvelope() throws Exception {
        mockMvc.perform(post("/api/v1/test-probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": -5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.details[0].field").value("quantity"));
    }

    @RestController
    @RequestMapping("/api/v1/test-probe")
    static class ProbeController {

        @GetMapping("/safety-stock")
        void throwSafetyStockViolation() {
            throw new DomainException(
                    ErrorCode.SAFETY_STOCK_VIOLATION,
                    "Transfer breaches donor safety stock.",
                    List.of(new ErrorResponse.FieldIssue("requestedQty", "Exceeds transferable surplus"))
            );
        }

        @PostMapping("/validate")
        void validateBody(@Valid @RequestBody ProbeRequest request) {
            // Validation probe
        }
    }

    record ProbeRequest(@Positive int quantity) {}
}
