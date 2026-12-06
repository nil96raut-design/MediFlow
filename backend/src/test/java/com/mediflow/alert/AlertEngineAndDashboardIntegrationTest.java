package com.mediflow.alert;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediflow.alert.domain.Alert;
import com.mediflow.alert.domain.AlertStatus;
import com.mediflow.alert.domain.AlertType;
import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.alert.service.AlertEngineService;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.security.JwtService;
import com.mediflow.consumption.domain.DailyConsumption;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AlertEngineAndDashboardIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AlertEngineService alertEngineService;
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
    private String netToken;
    private String pharmAToken;
    private String pharmBToken;

    private Medicine medLow;
    private Medicine medCritical;
    private Medicine medRisk;
    private Medicine medExpiry;

    @BeforeEach
    void setUp() {
        cleanAll();

        hospA = saveHospital("HOSP-AL-1", "Alpha General");
        hospB = saveHospital("HOSP-AL-2", "Beta Hub");

        User netAdmin = saveUser(null, "net-alert@med.test", UserRole.NETWORK_ADMIN);
        userA = saveUser(hospA.getId(), "pa@med.test", UserRole.PHARMACIST);
        User userB = saveUser(hospB.getId(), "pb@med.test", UserRole.PHARMACIST);

        netToken = jwtService.generateToken(netAdmin);
        pharmAToken = jwtService.generateToken(userA);
        pharmBToken = jwtService.generateToken(userB);

        medLow = saveMed("MED-LOW", "Amoxicillin", "Antibiotic", 100);
        medCritical = saveMed("MED-CRIT", "Insulin", "Endocrine", 100);
        medRisk = saveMed("MED-RISK", "Paracetamol", "Analgesic", 50);
        medExpiry = saveMed("MED-EXP", "Epinephrine", "Emergency", 10);
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    @Test
    void detectsAllFiveAlertConditionsDeduplicatesAndResolvesOnRestock() throws Exception {
        LocalDate today = LocalDate.now(clock);

        // 1. Low stock: 70 usable < 100 safety, > 25 critical floor (25%)
        saveBatch(hospA.getId(), medLow.getId(), "B-LOW-1", today.minusMonths(1), today.plusDays(120), 70, BatchStatus.ACTIVE);

        // 2. Critical inventory: 15 usable <= 25 critical floor
        saveBatch(hospA.getId(), medCritical.getId(), "B-CRIT-1", today.minusMonths(1), today.plusDays(120), 15, BatchStatus.ACTIVE);

        // 3. Stockout risk (calculated estimate): 112 usable (>= 50 safety, so NOT low stock),
        //    but 420 consumed over 14 days => 30/day avg => 3.73 days cover <= 5d threshold!
        saveBatch(hospA.getId(), medRisk.getId(), "B-RISK-1", today.minusMonths(1), today.plusDays(120), 112, BatchStatus.ACTIVE);
        DailyConsumption dc = new DailyConsumption();
        dc.setHospitalId(hospA.getId());
        dc.setMedicineId(medRisk.getId());
        dc.setConsumptionDate(today);
        dc.setQuantityConsumed(420);
        dc.setRecordedBy(userA.getId());
        consumptionRepository.save(dc);

        // 4. Expiring soon (10d <= 45d threshold) & Expired batch (-2d <= today)
        saveBatch(hospA.getId(), medExpiry.getId(), "B-SOON-1", today.minusMonths(5), today.plusDays(10), 20, BatchStatus.ACTIVE);
        InventoryBatch expiredBatch = saveBatch(hospA.getId(), medExpiry.getId(), "B-DEAD-1", today.minusYears(1), today.minusDays(2), 12, BatchStatus.ACTIVE);

        // Hosp B healthy batch for dashboard isolation checks
        saveBatch(hospB.getId(), medLow.getId(), "B-HB-1", today.minusMonths(1), today.plusDays(200), 300, BatchStatus.ACTIVE);

        // Run evaluation 1
        var run1 = alertEngineService.evaluateAllAlerts();
        assertThat(run1.createdCount()).isEqualTo(5);

        List<Alert> activeAlerts = alertRepository.searchAlerts(hospA.getId(), AlertStatus.OPEN, null, null);
        assertThat(activeAlerts)
                .extracting(Alert::getAlertType)
                .containsExactlyInAnyOrder(
                        AlertType.LOW_STOCK,
                        AlertType.CRITICAL_INVENTORY,
                        AlertType.STOCKOUT_RISK,
                        AlertType.EXPIRING_SOON,
                        AlertType.EXPIRED_BATCH
                );

        // Verify calculated estimate distinction
        Alert stockoutAlert = activeAlerts.stream()
                .filter(a -> a.getAlertType() == AlertType.STOCKOUT_RISK)
                .findFirst().orElseThrow();
        assertThat(stockoutAlert.isCalculatedEstimate()).isTrue();

        Alert lowStockAlert = activeAlerts.stream()
                .filter(a -> a.getAlertType() == AlertType.LOW_STOCK)
                .findFirst().orElseThrow();
        assertThat(lowStockAlert.isCalculatedEstimate()).isFalse();

        // Repeated scheduled evaluations MUST NOT duplicate alerts
        var run2 = alertEngineService.evaluateAllAlerts();
        var run3 = alertEngineService.evaluateAllAlerts();
        assertThat(run2.createdCount()).isZero();
        assertThat(run3.createdCount()).isZero();
        assertThat(alertRepository.countByStatusAndHospitalId(AlertStatus.OPEN, hospA.getId())).isEqualTo(5);

        // Cross-hospital acknowledge forbidden; Hosp A acknowledge succeeds
        mockMvc.perform(post("/api/v1/alerts/" + lowStockAlert.getId() + "/acknowledge")
                        .header("Authorization", "Bearer " + pharmBToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/alerts/" + lowStockAlert.getId() + "/acknowledge")
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"));

        // Dashboard analytics verification (Actual Metrics vs Calculated Estimates)
        mockMvc.perform(get("/api/v1/analytics/dashboard")
                        .param("days", "14")
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actualMetrics.totalHospitals").value(1))
                .andExpect(jsonPath("$.data.actualMetrics.totalMedicines").value(4))
                .andExpect(jsonPath("$.data.actualMetrics.totalAvailableStock").value(70 + 15 + 112 + 20))
                .andExpect(jsonPath("$.data.actualMetrics.lowStockMedicines").value(2))
                .andExpect(jsonPath("$.data.actualMetrics.expiringBatches").value(1))
                .andExpect(jsonPath("$.data.actualMetrics.expiredBatches").value(1))
                .andExpect(jsonPath("$.data.actualMetrics.openAlerts").value(4)) // 5 minus 1 acknowledged
                .andExpect(jsonPath("$.data.actualMetrics.pendingTransferRequests").value(0))
                .andExpect(jsonPath("$.data.calculatedEstimates.estimationWindowDays").value(14))
                .andExpect(jsonPath("$.data.calculatedEstimates.estimatedDailyBurnRate").value(30.0))
                .andExpect(jsonPath("$.data.calculatedEstimates.stockoutRiskMedicinesCount").value(1))
                .andExpect(jsonPath("$.data.consumptionTrend", hasSize(14)));

        // Category filter + Network Admin cross-hospital view
        mockMvc.perform(get("/api/v1/analytics/dashboard")
                        .param("days", "7")
                        .param("category", "Antibiotic")
                        .header("Authorization", "Bearer " + netToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actualMetrics.totalHospitals").value(2))
                .andExpect(jsonPath("$.data.actualMetrics.totalMedicines").value(1))
                .andExpect(jsonPath("$.data.actualMetrics.totalAvailableStock").value(370))
                .andExpect(jsonPath("$.data.consumptionTrend", hasSize(7)));

        // Restock medLow above safety stock & write off expired batch -> alerts auto-resolve!
        var restockLow = new InventoryDtos.PurchaseReceiptRequest(
                medLow.getId(), "B-LOW-1", "Sup", "Mfg",
                today.minusMonths(1), today.plusDays(120), 60, new BigDecimal("10.00"), "PO-RESTOCK", null
        );
        mockMvc.perform(post("/api/v1/inventory/purchase-receipts")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(restockLow)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/inventory/batches/" + expiredBatch.getId() + "/write-off-expired")
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk());

        var afterClear = alertEngineService.evaluateAllAlerts();
        assertThat(afterClear.resolvedCount()).isEqualTo(2);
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

    private Medicine saveMed(String code, String generic, String category, int safetyStock) {
        Medicine m = new Medicine();
        m.setMedicineCode(code);
        m.setGenericName(generic);
        m.setBrandName(generic + " Brand");
        m.setDosageForm("TABLET");
        m.setStrength("500mg");
        m.setUnitOfMeasure("UNITS");
        m.setCategory(category);
        m.setStorageType(StorageType.AMBIENT);
        m.setDefaultSafetyStockQty(safetyStock);
        m.setMinShelfLifeDays(15);
        return medicineRepository.save(m);
    }

    private InventoryBatch saveBatch(Long hospId, Long medId, String batchNo, LocalDate mfg, LocalDate exp, int qty, BatchStatus status) {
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
        b.setStatus(status);
        return batchRepository.save(b);
    }
}
