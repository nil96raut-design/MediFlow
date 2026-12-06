package com.mediflow.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.dto.AuthDtos;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.repository.StockMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private MedicineRepository medicineRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private HospitalRepository hospitalRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        movementRepository.deleteAll();
        batchRepository.deleteAll();
        medicineRepository.deleteAll();
        userRepository.deleteAll();
        hospitalRepository.deleteAll();

        Hospital hosp = new Hospital();
        hosp.setHospitalCode("HOSP-AUTH");
        hosp.setName("Auth Hospital");
        hosp.setCity("Delhi");
        hosp.setState("Delhi");
        hosp.setLatitude(new BigDecimal("28.600000"));
        hosp.setLongitude(new BigDecimal("77.200000"));
        hosp = hospitalRepository.save(hosp);

        User pharm = new User();
        pharm.setHospitalId(hosp.getId());
        pharm.setEmail("login@mediflow.test");
        pharm.setPasswordHash(passwordEncoder.encode("ValidPass123!"));
        pharm.setFullName("Login Pharmacist");
        pharm.setRole(UserRole.PHARMACIST);
        userRepository.save(pharm);
    }

    @Test
    void loginIssuesJwtAndFetchesMeProfile() throws Exception {
        var loginReq = new AuthDtos.LoginRequest("login@mediflow.test", "ValidPass123!");
        String res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.role").value("PHARMACIST"))
                .andExpect(jsonPath("$.data.user.hospitalCode").value("HOSP-AUTH"))
                .andReturn().getResponse().getContentAsString();

        String jwt = objectMapper.readTree(res).path("data").path("accessToken").asText();

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("login@mediflow.test"));

        var badReq = new AuthDtos.LoginRequest("login@mediflow.test", "WrongPass!");
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badReq)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }
}
