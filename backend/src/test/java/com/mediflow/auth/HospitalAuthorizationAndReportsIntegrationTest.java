package com.mediflow.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.dto.MedicineDtos;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.security.JwtService;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.repository.DemandForecastRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import com.mediflow.transfer.dto.TransferDtos;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import org.junit.jupiter.api.AfterEach;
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
import java.time.Clock;
import java.time.LocalDate;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HospitalAuthorizationAndReportsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TransferReceiptRepository receiptRepository;
    @Autowired private TransferBatchAllocationRepository allocationRepository;
    @Autowired private TransferRepository transferRepository;
    @Autowired private RedistributionRecommendationRepository recommendationRepository;
    @Autowired private DemandForecastRepository forecastRepository;
    @Autowired private HospitalMedicinePolicyRepository policyRepository;
    @Autowired private AlertRepository alertRepository;
    @Autowired private DailyConsumptionRepository consumptionRepository;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private MedicineRepository medicineRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private HospitalRepository hospitalRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private Clock clock;

    private Hospital hospitalA;
    private Hospital hospitalB;
    private Medicine medicine;
    private String netToken;
    private String adminAToken;
    private String pharmAToken;
    private String analystAToken;
    private String pharmBToken;

    @BeforeEach
    void setUp() {
        cleanAll();

        hospitalA = saveHospital("HOSP-RBAC-A", "Alpha Hospital", "Delhi", "Delhi");
        hospitalB = saveHospital("HOSP-RBAC-B", "Beta Hospital", "Gurugram", "Haryana");

        netToken = jwtService.generateToken(saveUser(null, "net@rbac.test", UserRole.NETWORK_ADMIN));
        adminAToken = jwtService.generateToken(saveUser(hospitalA.getId(), "admina@rbac.test", UserRole.HOSPITAL_ADMIN));
        pharmAToken = jwtService.generateToken(saveUser(hospitalA.getId(), "pharma@rbac.test", UserRole.PHARMACIST));
        analystAToken = jwtService.generateToken(saveUser(hospitalA.getId(), "analysta@rbac.test", UserRole.ANALYST));
        pharmBToken = jwtService.generateToken(saveUser(hospitalB.getId(), "pharmb@rbac.test", UserRole.PHARMACIST));

        medicine = new Medicine();
        medicine.setMedicineCode("MED-RBAC-01");
        medicine.setGenericName("Azithromycin");
        medicine.setBrandName("Azithral");
        medicine.setDosageForm("TABLET");
        medicine.setStrength("500mg");
        medicine.setUnitOfMeasure("TABLETS");
        medicine.setCategory("Antibiotic");
        medicine.setStorageType(StorageType.AMBIENT);
        medicine.setDefaultSafetyStockQty(50);
        medicine.setMinShelfLifeDays(15);
        medicine = medicineRepository.save(medicine);

        LocalDate today = LocalDate.now(clock);
        saveBatch(hospitalA.getId(), medicine.getId(), "BATCH-RBAC-A1", today.plusDays(100), 120);
        saveBatch(hospitalB.getId(), medicine.getId(), "BATCH-RBAC-B1", today.plusDays(120), 200);
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    @Test
    void enforcesRolePermissionsAndCrossHospitalIsolationAcrossAllModules() throws Exception {
        // Unauthenticated caller rejected with 401
        mockMvc.perform(get("/api/v1/hospitals/overview"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/analytics/reports"))
                .andExpect(status().isUnauthorized());

        // Analyst can read own hospital analytics, overview, inventory, forecasts, alerts
        mockMvc.perform(get("/api/v1/hospitals/overview")
                        .header("Authorization", "Bearer " + analystAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].hospitalCode").value("HOSP-RBAC-A"));

        mockMvc.perform(get("/api/v1/analytics/reports")
                        .header("Authorization", "Bearer " + analystAToken))
                .andExpect(status().isOk());

        // Analyst is strictly read-only across all mutation endpoints
        var validMedReq = new MedicineDtos.CreateMedicineRequest(
                "MED-X", "Test Generic", "Test Brand", "TABLET", "10mg", "TABLETS",
                "Other", StorageType.AMBIENT, 10, 10
        );
        mockMvc.perform(post("/api/v1/medicines")
                        .header("Authorization", "Bearer " + analystAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validMedReq)))
                .andExpect(status().isForbidden());

        LocalDate today = LocalDate.now(clock);
        var validStockReq = new InventoryDtos.OpeningStockRequest(
                medicine.getId(), "BATCH-ANALYST-TRY", "Sup", "Mfg",
                today.minusMonths(1), today.plusMonths(6), 10, new BigDecimal("5.00"), null
        );
        mockMvc.perform(post("/api/v1/inventory/opening-stock")
                        .header("Authorization", "Bearer " + analystAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validStockReq)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/forecasts/recalculate")
                        .header("Authorization", "Bearer " + analystAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/redistribution/generate")
                        .header("Authorization", "Bearer " + analystAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/alerts/evaluate")
                        .header("Authorization", "Bearer " + analystAToken))
                .andExpect(status().isForbidden());

        var validTrfReq = new TransferDtos.CreateTransferRequest(
                null, hospitalB.getId(), hospitalA.getId(), medicine.getId(), 10, null, "Test", null
        );
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + analystAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validTrfReq)))
                .andExpect(status().isForbidden());

        // Cross-hospital query attempts with forged hospitalId denied cleanly (403 HOSPITAL_ACCESS_DENIED)
        mockMvc.perform(get("/api/v1/analytics/reports")
                        .param("hospitalId", String.valueOf(hospitalB.getId()))
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"));

        mockMvc.perform(get("/api/v1/alerts")
                        .param("hospitalId", String.valueOf(hospitalB.getId()))
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"));

        mockMvc.perform(get("/api/v1/forecasts")
                        .param("hospitalId", String.valueOf(hospitalA.getId()))
                        .header("Authorization", "Bearer " + pharmBToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"));

        mockMvc.perform(get("/api/v1/ledger/movements")
                        .param("hospitalId", String.valueOf(hospitalB.getId()))
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"));

        // Network admin sees both hospitals in overview and can filter reports by specific hospitalId
        mockMvc.perform(get("/api/v1/hospitals/overview")
                        .header("Authorization", "Bearer " + netToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)));

        mockMvc.perform(get("/api/v1/analytics/reports")
                        .param("hospitalId", String.valueOf(hospitalB.getId()))
                        .header("Authorization", "Bearer " + netToken))
                .andExpect(status().isOk());
    }

    private void cleanAll() {
        receiptRepository.deleteAll();
        allocationRepository.deleteAll();
        transferRepository.deleteAll();
        recommendationRepository.deleteAll();
        forecastRepository.deleteAll();
        policyRepository.deleteAll();
        alertRepository.deleteAll();
        consumptionRepository.deleteAll();
        movementRepository.deleteAll();
        batchRepository.deleteAll();
        medicineRepository.deleteAll();
        userRepository.deleteAll();
        hospitalRepository.deleteAll();
    }

    private Hospital saveHospital(String code, String name, String city, String state) {
        Hospital h = new Hospital();
        h.setHospitalCode(code);
        h.setName(name);
        h.setCity(city);
        h.setState(state);
        h.setLatitude(new BigDecimal("28.600000"));
        h.setLongitude(new BigDecimal("77.200000"));
        return hospitalRepository.save(h);
    }

    private User saveUser(Long hospitalId, String email, UserRole role) {
        User u = new User();
        u.setHospitalId(hospitalId);
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("FixtureSecret123!"));
        u.setFullName(email);
        u.setRole(role);
        return userRepository.save(u);
    }

    private void saveBatch(Long hospId, Long medId, String batchNo, LocalDate exp, int qty) {
        InventoryBatch b = new InventoryBatch();
        b.setHospitalId(hospId);
        b.setMedicineId(medId);
        b.setBatchNumber(batchNo);
        b.setSupplierName("Sup");
        b.setManufacturerName("Mfg");
        b.setManufactureDate(exp.minusMonths(4));
        b.setExpiryDate(exp);
        b.setInitialQuantity(qty);
        b.setQuantityOnHand(qty);
        b.setUnitCost(new BigDecimal("5.00"));
        b.setStatus(BatchStatus.ACTIVE);
        batchRepository.save(b);
    }
}
