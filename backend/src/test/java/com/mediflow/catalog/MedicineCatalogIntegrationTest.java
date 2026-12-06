package com.mediflow.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.dto.MedicineDtos;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.security.JwtService;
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

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MedicineCatalogIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private MedicineRepository medicineRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private HospitalRepository hospitalRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

    private String networkToken;
    private String pharmacistToken;

    @BeforeEach
    void setUp() {
        movementRepository.deleteAll();
        batchRepository.deleteAll();
        medicineRepository.deleteAll();
        userRepository.deleteAll();
        hospitalRepository.deleteAll();

        Hospital hosp = new Hospital();
        hosp.setHospitalCode("HOSP-T1");
        hosp.setName("Test City Hospital");
        hosp.setCity("Delhi");
        hosp.setState("Delhi");
        hosp.setLatitude(new BigDecimal("28.600000"));
        hosp.setLongitude(new BigDecimal("77.200000"));
        hosp = hospitalRepository.save(hosp);

        User networkAdmin = new User();
        networkAdmin.setEmail("net@mediflow.test");
        networkAdmin.setPasswordHash(passwordEncoder.encode("Secret123!"));
        networkAdmin.setFullName("Net Admin");
        networkAdmin.setRole(UserRole.NETWORK_ADMIN);
        networkAdmin = userRepository.save(networkAdmin);

        User pharmacist = new User();
        pharmacist.setHospitalId(hosp.getId());
        pharmacist.setEmail("pharm@mediflow.test");
        pharmacist.setPasswordHash(passwordEncoder.encode("Secret123!"));
        pharmacist.setFullName("Pharm User");
        pharmacist.setRole(UserRole.PHARMACIST);
        pharmacist = userRepository.save(pharmacist);

        networkToken = jwtService.generateToken(networkAdmin);
        pharmacistToken = jwtService.generateToken(pharmacist);
    }

    @Test
    void medicineCrudSearchAndCanonicalIdentityEnforcement() throws Exception {
        var createReq = new MedicineDtos.CreateMedicineRequest(
                "MED-AMOX-500",
                "Amoxicillin",
                "Moxikind",
                "CAPSULE",
                "500mg",
                "CAPSULES",
                "Antibiotic",
                StorageType.AMBIENT,
                150,
                15
        );

        // Pharmacist cannot mutate master medicine catalog
        mockMvc.perform(post("/api/v1/medicines")
                        .header("Authorization", "Bearer " + pharmacistToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"));

        // Network admin creates medicine
        String responseJson = mockMvc.perform(post("/api/v1/medicines")
                        .header("Authorization", "Bearer " + networkToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.medicineCode").value("MED-AMOX-500"))
                .andExpect(jsonPath("$.data.genericName").value("Amoxicillin"))
                .andReturn().getResponse().getContentAsString();

        Long medId = objectMapper.readTree(responseJson).path("data").path("id").asLong();

        // Duplicate canonical identity (case-insensitive) with different code must fail
        var dupIdentityReq = new MedicineDtos.CreateMedicineRequest(
                "MED-AMOX-ALT",
                "amoxicillin",
                "Novamox",
                "capsule",
                "500mg",
                "capsules",
                "Antibiotic",
                StorageType.AMBIENT,
                100,
                15
        );
        mockMvc.perform(post("/api/v1/medicines")
                        .header("Authorization", "Bearer " + networkToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupIdentityReq)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("DUPLICATE_RESOURCE"));

        // Different strength is distinct medicine identity and allowed
        var med250Req = new MedicineDtos.CreateMedicineRequest(
                "MED-AMOX-250",
                "Amoxicillin",
                "Novamox 250",
                "CAPSULE",
                "250mg",
                "CAPSULES",
                "Antibiotic",
                StorageType.AMBIENT,
                120,
                15
        );
        mockMvc.perform(post("/api/v1/medicines")
                        .header("Authorization", "Bearer " + networkToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(med250Req)))
                .andExpect(status().isCreated());

        // Search by brand name
        mockMvc.perform(get("/api/v1/medicines")
                        .param("q", "Moxikind")
                        .header("Authorization", "Bearer " + pharmacistToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].medicineCode").value("MED-AMOX-500"));

        // Search by generic name finds both 250mg & 500mg
        mockMvc.perform(get("/api/v1/medicines")
                        .param("q", "Amox")
                        .header("Authorization", "Bearer " + pharmacistToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)));

        // Update medicine metadata
        var updateReq = new MedicineDtos.UpdateMedicineRequest(
                "Amoxicillin",
                "Moxikind Forte",
                "CAPSULE",
                "500mg",
                "CAPSULES",
                "Broad-Spectrum Antibiotic",
                StorageType.AMBIENT,
                200,
                20,
                true
        );
        mockMvc.perform(put("/api/v1/medicines/" + medId)
                        .header("Authorization", "Bearer " + networkToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.brandName").value("Moxikind Forte"))
                .andExpect(jsonPath("$.data.defaultSafetyStockQty").value(200));

        // Soft deactivate medicine
        mockMvc.perform(delete("/api/v1/medicines/" + medId)
                        .header("Authorization", "Bearer " + networkToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(get("/api/v1/medicines")
                        .param("activeOnly", "true")
                        .header("Authorization", "Bearer " + networkToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)));
    }
}
