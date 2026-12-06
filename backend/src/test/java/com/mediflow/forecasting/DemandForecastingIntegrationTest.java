package com.mediflow.forecasting;

import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.HospitalMedicinePolicy;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.security.JwtService;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.repository.DemandForecastRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.repository.StockMovementRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DemandForecastingIntegrationTest {

    @Autowired private MockMvc mockMvc;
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

    private Hospital hospA;
    private Hospital hospB;
    private User userA;
    private Medicine medFull;
    private Medicine medSparse;
    private Medicine medNoDemand;
    private String pharmAToken;
    private String pharmBToken;
    private String analystAToken;

    @BeforeEach
    void setUp() {
        cleanAll();

        hospA = saveHospital("HOSP-F1", "Alpha Hospital");
        hospB = saveHospital("HOSP-F2", "Beta Hospital");

        userA = saveUser(hospA.getId(), "pf-a@med.test", UserRole.PHARMACIST);
        User userB = saveUser(hospB.getId(), "pf-b@med.test", UserRole.PHARMACIST);
        User analystA = saveUser(hospA.getId(), "af-a@med.test", UserRole.ANALYST);

        pharmAToken = jwtService.generateToken(userA);
        pharmBToken = jwtService.generateToken(userB);
        analystAToken = jwtService.generateToken(analystA);

        medFull = saveMed("MED-F-FULL", "Amoxicillin", 50);
        medSparse = saveMed("MED-F-LOW", "Insulin", 40);
        medNoDemand = saveMed("MED-F-NONE", "Cefixime", 30);

        LocalDate today = LocalDate.now(clock);

        // Hosp A: 35d history for medFull -> days -34..-7 = 10/d, days -6..0 = 20/d -> daily = 17.75
        for (int offset = 34; offset >= 0; offset--) {
            saveConsumption(hospA.getId(), medFull.getId(), today.minusDays(offset), offset <= 6 ? 20 : 10);
        }
        saveBatch(hospA.getId(), medFull.getId(), "B-F-1", today.minusMonths(1), today.plusDays(120), 100);

        // Policy override sets safety=50, reorder=180 on medFull at Hosp A
        HospitalMedicinePolicy policy = new HospitalMedicinePolicy();
        policy.setHospitalId(hospA.getId());
        policy.setMedicineId(medFull.getId());
        policy.setSafetyStockQty(50);
        policy.setReorderPointQty(180);
        policyRepository.save(policy);

        // Hosp A: sparse 2d history on medSparse
        saveConsumption(hospA.getId(), medSparse.getId(), today.minusDays(1), 5);
        saveConsumption(hospA.getId(), medSparse.getId(), today, 7);
        saveBatch(hospA.getId(), medSparse.getId(), "B-F-2", today.minusMonths(1), today.plusDays(120), 60);

        // Hosp A: stock exists for medNoDemand with zero consumption -> UNAVAILABLE
        saveBatch(hospA.getId(), medNoDemand.getId(), "B-F-3", today.minusMonths(1), today.plusDays(120), 90);

        // Hosp B: healthy stock for isolation tests
        saveBatch(hospB.getId(), medFull.getId(), "B-HB-1", today.minusMonths(1), today.plusDays(120), 500);
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    @Test
    void persistsUpsertsForecastsReturnsTrendAndEvaluatesMaeMapeWithIsolation() throws Exception {
        // Analyst blocked from triggering recalculate
        mockMvc.perform(post("/api/v1/forecasts/recalculate")
                        .header("Authorization", "Bearer " + analystAToken))
                .andExpect(status().isForbidden());

        // Pharmacist A triggers recalculate twice -> idempotent upsert on demand_forecasts
        mockMvc.perform(post("/api/v1/forecasts/recalculate")
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.modelVersion").value("WMA_7_28_V1"))
                .andExpect(jsonPath("$.data.pairsEvaluated").value(3))
                .andExpect(jsonPath("$.data.unavailableCount").value(1))
                .andExpect(jsonPath("$.data.lowConfidenceCount").value(1))
                .andExpect(jsonPath("$.data.shortageCount").value(1));

        assertThat(forecastRepository.count()).isEqualTo(3);

        mockMvc.perform(post("/api/v1/forecasts/recalculate")
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk());
        assertThat(forecastRepository.count()).isEqualTo(3);

        // Verify persisted HIGH confidence forecast metrics
        mockMvc.perform(get("/api/v1/forecasts")
                        .param("confidence", "HIGH")
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].medicineCode").value("MED-F-FULL"))
                .andExpect(jsonPath("$.data[0].avgLast7d").value(20.0))
                .andExpect(jsonPath("$.data[0].avgLast28d").value(12.5))
                .andExpect(jsonPath("$.data[0].avgDailyDemand").value(17.75))
                .andExpect(jsonPath("$.data[0].predicted7dDemand").value(124.25))
                .andExpect(jsonPath("$.data[0].predicted14dDemand").value(248.5))
                .andExpect(jsonPath("$.data[0].reorderPointQty").value(180))
                .andExpect(jsonPath("$.data[0].predictedShortageQty").value(149))
                .andExpect(jsonPath("$.data[0].daysOfCover").value(5.63))
                .andExpect(jsonPath("$.data[0].modelVersion").value("WMA_7_28_V1"));

        // Verify UNAVAILABLE forecast safely omits daysOfCover
        mockMvc.perform(get("/api/v1/forecasts")
                        .param("confidence", "UNAVAILABLE")
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].medicineCode").value("MED-F-NONE"))
                .andExpect(jsonPath("$.data[0].daysOfCover").value(nullValue()));

        // Verify trend + MAE/MAPE held-out evaluation endpoint (28 historical + 14 forecast = 42 points)
        mockMvc.perform(get("/api/v1/forecasts/medicine/" + medFull.getId() + "/trend")
                        .param("horizonDays", "14")
                        .param("holdoutDays", "7")
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.forecast.modelVersion").value("WMA_7_28_V1"))
                .andExpect(jsonPath("$.data.series", hasSize(42)))
                .andExpect(jsonPath("$.data.evaluation.status").value("EVALUATED"))
                .andExpect(jsonPath("$.data.evaluation.evaluatedPointsCount").value(7))
                .andExpect(jsonPath("$.data.evaluation.mae").value(notNullValue()))
                .andExpect(jsonPath("$.data.evaluation.mape").value(notNullValue()));

        // Sparse medicine shows INSUFFICIENT_HISTORY on holdout accuracy evaluation
        mockMvc.perform(get("/api/v1/forecasts/evaluation")
                        .param("medicineId", String.valueOf(medSparse.getId()))
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INSUFFICIENT_HISTORY"))
                .andExpect(jsonPath("$.data.mae").value(nullValue()));

        // Cross-hospital access forbidden
        mockMvc.perform(get("/api/v1/forecasts")
                        .param("hospitalId", String.valueOf(hospA.getId()))
                        .header("Authorization", "Bearer " + pharmBToken))
                .andExpect(status().isForbidden());
    }

    private void cleanAll() {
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

    private Medicine saveMed(String code, String generic, int safety) {
        Medicine m = new Medicine();
        m.setMedicineCode(code);
        m.setGenericName(generic);
        m.setBrandName(generic + " Brand");
        m.setDosageForm("CAPSULE");
        m.setStrength("500mg");
        m.setUnitOfMeasure("UNITS");
        m.setCategory("General");
        m.setStorageType(StorageType.AMBIENT);
        m.setDefaultSafetyStockQty(safety);
        m.setMinShelfLifeDays(15);
        return medicineRepository.save(m);
    }

    private void saveBatch(Long hospId, Long medId, String batchNo, LocalDate mfg, LocalDate exp, int qty) {
        InventoryBatch b = new InventoryBatch();
        b.setHospitalId(hospId);
        b.setMedicineId(medId);
        b.setBatchNumber(batchNo);
        b.setSupplierName("Sup");
        b.setManufacturerName("Mfg");
        b.setManufactureDate(mfg);
        b.setExpiryDate(exp);
        b.setInitialQuantity(qty);
        b.setQuantityOnHand(qty);
        b.setUnitCost(new BigDecimal("10.00"));
        b.setStatus(BatchStatus.ACTIVE);
        batchRepository.save(b);
    }

    private void saveConsumption(Long hospId, Long medId, LocalDate date, int qty) {
        DailyConsumption dc = new DailyConsumption();
        dc.setHospitalId(hospId);
        dc.setMedicineId(medId);
        dc.setConsumptionDate(date);
        dc.setQuantityConsumed(qty);
        dc.setRecordedBy(userA.getId());
        consumptionRepository.save(dc);
    }
}
