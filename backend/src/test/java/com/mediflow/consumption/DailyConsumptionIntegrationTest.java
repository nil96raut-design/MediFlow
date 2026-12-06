package com.mediflow.consumption;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.security.JwtService;
import com.mediflow.consumption.dto.ConsumptionDtos;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.repository.StockMovementRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DailyConsumptionIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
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

    private Hospital hospA;
    private Hospital hospB;
    private Medicine med;
    private String pharmAToken;
    private String pharmBToken;

    @BeforeEach
    void setUp() {
        cleanAll();

        hospA = saveHospital("HOSP-CA", "Hospital Alpha");
        hospB = saveHospital("HOSP-CB", "Hospital Beta");

        pharmAToken = jwtService.generateToken(saveUser(hospA.getId(), "ca@med.test", UserRole.PHARMACIST));
        pharmBToken = jwtService.generateToken(saveUser(hospB.getId(), "cb@med.test", UserRole.PHARMACIST));

        Medicine m = new Medicine();
        m.setMedicineCode("MED-CEFT-1G");
        m.setGenericName("Ceftriaxone");
        m.setBrandName("Monocef");
        m.setDosageForm("VIAL");
        m.setStrength("1g");
        m.setUnitOfMeasure("VIALS");
        m.setCategory("Antibiotic");
        m.setStorageType(StorageType.AMBIENT);
        m.setDefaultSafetyStockQty(50);
        m.setMinShelfLifeDays(15);
        med = medicineRepository.save(m);
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    @Test
    void recordsAtomicFefoMultiBatchConsumptionAndBlocksInvalidRequests() throws Exception {
        LocalDate today = LocalDate.now(clock);

        // Batch 1 (expires in 15d, 30 vials) + Batch 2 (expires in 90d, 50 vials)
        var b1 = new InventoryDtos.OpeningStockRequest(
                med.getId(), "B-FEFO-1", "Sup1", "Mfg1",
                today.minusMonths(2), today.plusDays(15), 30, new BigDecimal("50.00"), null
        );
        var b2 = new InventoryDtos.PurchaseReceiptRequest(
                med.getId(), "B-FEFO-2", "Sup1", "Mfg1",
                today.minusMonths(1), today.plusDays(90), 50, new BigDecimal("52.00"), "PO-1", null
        );
        mockMvc.perform(post("/api/v1/inventory/opening-stock")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(b1)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/inventory/purchase-receipts")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(b2)))
                .andExpect(status().isCreated());

        // Add expired batch in Hosp A (must NEVER be consumed!)
        InventoryBatch expired = new InventoryBatch();
        expired.setHospitalId(hospA.getId());
        expired.setMedicineId(med.getId());
        expired.setBatchNumber("B-EXP-00");
        expired.setSupplierName("Sup1");
        expired.setManufacturerName("Mfg1");
        expired.setManufactureDate(today.minusYears(1));
        expired.setExpiryDate(today.minusDays(2));
        expired.setInitialQuantity(40);
        expired.setQuantityOnHand(40);
        expired.setUnitCost(new BigDecimal("40.00"));
        expired.setStatus(BatchStatus.ACTIVE);
        batchRepository.save(expired);

        // Consume 45 vials -> FEFO splits 30 from B-FEFO-1 and 15 from B-FEFO-2
        var req = new ConsumptionDtos.RecordConsumptionRequest(
                med.getId(), null, today.minusDays(1), 45, "Surgical Ward", "Daily ward usage"
        );
        mockMvc.perform(post("/api/v1/consumption")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.consumption.quantityConsumed").value(45))
                .andExpect(jsonPath("$.data.consumption.consumptionDate").value(today.minusDays(1).toString()))
                .andExpect(jsonPath("$.data.fefoBatchDeductions", hasSize(2)))
                .andExpect(jsonPath("$.data.fefoBatchDeductions[0].batchNumber").value("B-FEFO-1"))
                .andExpect(jsonPath("$.data.fefoBatchDeductions[0].balanceAfter").value(0))
                .andExpect(jsonPath("$.data.fefoBatchDeductions[1].batchNumber").value("B-FEFO-2"))
                .andExpect(jsonPath("$.data.fefoBatchDeductions[1].balanceAfter").value(35));

        assertThat(consumptionRepository.count()).isEqualTo(1);
        assertThat(movementRepository.count()).isEqualTo(4); // 2 intakes + 2 FEFO consumptions

        // Future date rejected atomically
        var futureReq = new ConsumptionDtos.RecordConsumptionRequest(
                med.getId(), null, today.plusDays(1), 5, "OPD", null
        );
        mockMvc.perform(post("/api/v1/consumption")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(futureReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Over-consumption (> 35 usable; ignores 40 expired!) rolls back completely
        var overReq = new ConsumptionDtos.RecordConsumptionRequest(
                med.getId(), null, today, 50, "ICU", null
        );
        mockMvc.perform(post("/api/v1/consumption")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(overReq)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INSUFFICIENT_USABLE_STOCK"));

        assertThat(consumptionRepository.count()).isEqualTo(1);

        // Hospital isolation on consumption history
        mockMvc.perform(get("/api/v1/consumption")
                        .header("Authorization", "Bearer " + pharmBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));

        mockMvc.perform(get("/api/v1/consumption")
                        .param("hospitalId", String.valueOf(hospA.getId()))
                        .header("Authorization", "Bearer " + pharmBToken))
                .andExpect(status().isForbidden());
    }

    private void cleanAll() {
        alertRepository.deleteAll();
        consumptionRepository.deleteAll();
        movementRepository.deleteAll();
        batchRepository.deleteAll();
        medicineRepository.deleteAll();
        userRepository.deleteAll();
        hospitalRepository.deleteAll();
    }

    private Hospital saveHospital(String code, String name) {
        Hospital h = new Hospital();
        h.setHospitalCode(code);
        h.setName(name);
        h.setCity("Delhi");
        h.setState("Delhi");
        h.setLatitude(new BigDecimal("28.600000"));
        h.setLongitude(new BigDecimal("77.200000"));
        return hospitalRepository.save(h);
    }

    private User saveUser(Long hospitalId, String email, UserRole role) {
        User u = new User();
        u.setHospitalId(hospitalId);
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("Secret123!"));
        u.setFullName(email);
        u.setRole(role);
        return userRepository.save(u);
    }
}
