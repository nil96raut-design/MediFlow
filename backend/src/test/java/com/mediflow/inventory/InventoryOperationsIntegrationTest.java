package com.mediflow.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.security.JwtService;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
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
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InventoryOperationsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private MedicineRepository medicineRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private HospitalRepository hospitalRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

    private Hospital hospitalA;
    private Hospital hospitalB;
    private Medicine medicine;
    private String pharmAToken;
    private String pharmBToken;
    private String networkToken;

    @BeforeEach
    void setUp() {
        movementRepository.deleteAll();
        batchRepository.deleteAll();
        medicineRepository.deleteAll();
        userRepository.deleteAll();
        hospitalRepository.deleteAll();

        hospitalA = saveHospital("HOSP-A", "Hospital Alpha");
        hospitalB = saveHospital("HOSP-B", "Hospital Beta");

        User netAdmin = saveUser(null, "net@test.med", UserRole.NETWORK_ADMIN);
        User pharmA = saveUser(hospitalA.getId(), "pharma@a.med", UserRole.PHARMACIST);
        User pharmB = saveUser(hospitalB.getId(), "pharma@b.med", UserRole.PHARMACIST);

        networkToken = jwtService.generateToken(netAdmin);
        pharmAToken = jwtService.generateToken(pharmA);
        pharmBToken = jwtService.generateToken(pharmB);

        Medicine m = new Medicine();
        m.setMedicineCode("MED-AMOX-500");
        m.setGenericName("Amoxicillin");
        m.setBrandName("Moxikind");
        m.setDosageForm("CAPSULE");
        m.setStrength("500mg");
        m.setUnitOfMeasure("CAPSULES");
        m.setCategory("Antibiotic");
        m.setStorageType(StorageType.AMBIENT);
        m.setDefaultSafetyStockQty(50);
        m.setMinShelfLifeDays(15);
        medicine = medicineRepository.save(m);
    }

    @Test
    void rejectsInvalidAndExpiredBatchDates() throws Exception {
        LocalDate today = LocalDate.now();

        // Manufacture date in future
        var futureMfg = new InventoryDtos.OpeningStockRequest(
                medicine.getId(), "B-FUT", "MedLine", "Sun Pharma",
                today.plusDays(2), today.plusMonths(6), 50, new BigDecimal("10.00"), null
        );
        mockMvc.perform(post("/api/v1/inventory/opening-stock")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(futureMfg)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INVALID_BATCH_DATES"));

        // Expiry before manufacture date
        var expiryBeforeMfg = new InventoryDtos.OpeningStockRequest(
                medicine.getId(), "B-INV", "MedLine", "Sun Pharma",
                today.minusDays(10), today.minusDays(20), 50, new BigDecimal("10.00"), null
        );
        mockMvc.perform(post("/api/v1/inventory/opening-stock")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(expiryBeforeMfg)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INVALID_BATCH_DATES"));

        // Already expired batch
        var alreadyExpired = new InventoryDtos.PurchaseReceiptRequest(
                medicine.getId(), "B-EXP", "MedLine", "Sun Pharma",
                today.minusYears(1), today.minusDays(1), 50, new BigDecimal("10.00"), "PO-1", null
        );
        mockMvc.perform(post("/api/v1/inventory/purchase-receipts")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(alreadyExpired)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("EXPIRED_BATCH_PROHIBITED"));
    }

    @Test
    void openingStockPurchaseFefoConsumptionAdjustmentAndLedgerReconciliation() throws Exception {
        LocalDate today = LocalDate.now();

        // 1. Opening stock (expires in 20 days -> FEFO first)
        var openingReq = new InventoryDtos.OpeningStockRequest(
                medicine.getId(), "BATCH-OPEN-01", "Alpha Suppliers", "Cipla",
                today.minusMonths(3), today.plusDays(20), 40, new BigDecimal("8.50"), "Opening audit"
        );
        String openRes = mockMvc.perform(post("/api/v1/inventory/opening-stock")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(openingReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.movementType").value("OPENING_STOCK"))
                .andExpect(jsonPath("$.data.totalQuantityChanged").value(40))
                .andReturn().getResponse().getContentAsString();
        Long batch1Id = objectMapper.readTree(openRes).path("data").path("affectedBatches").get(0).path("batchId").asLong();

        // Duplicate opening stock for same batch rejected
        mockMvc.perform(post("/api/v1/inventory/opening-stock")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(openingReq)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("DUPLICATE_RESOURCE"));

        // 2. Purchase receipt (new batch expiring in 120 days -> FEFO second), then additional receipt into same batch
        var purchaseReq = new InventoryDtos.PurchaseReceiptRequest(
                medicine.getId(), "BATCH-PO-02", "Prime Wholesale", "Sun Pharma",
                today.minusMonths(1), today.plusDays(120), 50, new BigDecimal("9.00"), "GRN-1001", "Initial PO"
        );
        mockMvc.perform(post("/api/v1/inventory/purchase-receipts")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(purchaseReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.movementType").value("PURCHASE_RECEIPT"));

        var secondPurchase = new InventoryDtos.PurchaseReceiptRequest(
                medicine.getId(), "BATCH-PO-02", "Prime Wholesale", "Sun Pharma",
                today.minusMonths(1), today.plusDays(120), 10, new BigDecimal("9.00"), "GRN-1002", "Top-up delivery"
        );
        String po2Res = mockMvc.perform(post("/api/v1/inventory/purchase-receipts")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(secondPurchase)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.affectedBatches[0].balanceAfter").value(60))
                .andReturn().getResponse().getContentAsString();
        Long batch2Id = objectMapper.readTree(po2Res).path("data").path("affectedBatches").get(0).path("batchId").asLong();

        // 3. FEFO Consumption of 70 units -> drains BATCH-OPEN-01 (40 -> 0) and deducts 30 from BATCH-PO-02 (60 -> 30)
        var consumeReq = new InventoryDtos.ConsumptionRequest(medicine.getId(), null, 70, "ICU", "Shift dispensing");
        mockMvc.perform(post("/api/v1/inventory/consumption")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(consumeReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.movementType").value("CONSUMPTION"))
                .andExpect(jsonPath("$.data.totalQuantityChanged").value(-70))
                .andExpect(jsonPath("$.data.affectedBatches", hasSize(2)))
                .andExpect(jsonPath("$.data.affectedBatches[0].batchNumber").value("BATCH-OPEN-01"))
                .andExpect(jsonPath("$.data.affectedBatches[0].balanceAfter").value(0))
                .andExpect(jsonPath("$.data.affectedBatches[1].batchNumber").value("BATCH-PO-02"))
                .andExpect(jsonPath("$.data.affectedBatches[1].balanceAfter").value(30));

        InventoryBatch b1After = batchRepository.findById(batch1Id).orElseThrow();
        InventoryBatch b2After = batchRepository.findById(batch2Id).orElseThrow();
        assertThat(b1After.getStatus()).isEqualTo(BatchStatus.DEPLETED);
        assertThat(b1After.getQuantityOnHand()).isZero();
        assertThat(b2After.getQuantityOnHand()).isEqualTo(30);

        // Over-consumption (> 30) fails atomically with zero change
        var overConsume = new InventoryDtos.ConsumptionRequest(medicine.getId(), null, 35, "ICU", "Too large");
        mockMvc.perform(post("/api/v1/inventory/consumption")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(overConsume)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INSUFFICIENT_USABLE_STOCK"));

        assertThat(batchRepository.findById(batch2Id).orElseThrow().getQuantityOnHand()).isEqualTo(30);

        // 4. Stock adjustment (-5 damaged, then negative-causing -50 rejected)
        var validAdjust = new InventoryDtos.StockAdjustmentRequest(batch2Id, -5, "Damaged vials during audit", "ADJ-01");
        mockMvc.perform(post("/api/v1/inventory/adjustments")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validAdjust)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.affectedBatches[0].balanceAfter").value(25));

        var negativeAdjust = new InventoryDtos.StockAdjustmentRequest(batch2Id, -50, "Invalid over-deduction", "ADJ-02");
        mockMvc.perform(post("/api/v1/inventory/adjustments")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(negativeAdjust)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INSUFFICIENT_USABLE_STOCK"));

        // 5. No direct controller quantity update endpoint exists
        mockMvc.perform(patch("/api/v1/inventory/batches/" + batch2Id)
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantityOnHand\": 999}"))
                .andExpect(status().isNotFound());

        // 6. Verify ledger sum == current quantity_on_hand for every batch
        for (InventoryBatch batch : List.of(b1After, batchRepository.findById(batch2Id).orElseThrow())) {
            int ledgerSum = movementRepository.findByBatchIdOrderByIdAsc(batch.getId())
                    .stream().mapToInt(StockMovement::getQuantityDelta).sum();
            assertThat(ledgerSum).isEqualTo(batch.getQuantityOnHand());
        }
    }

    @Test
    void enforcesHospitalIsolationAndBlocksExpiredWriteOffMisuse() throws Exception {
        LocalDate today = LocalDate.now();

        var openA = new InventoryDtos.OpeningStockRequest(
                medicine.getId(), "BATCH-HOSP-A", "Supplier A", "Mfg A",
                today.minusMonths(1), today.plusMonths(6), 100, new BigDecimal("5.00"), null
        );
        String resA = mockMvc.perform(post("/api/v1/inventory/opening-stock")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(openA)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long batchAId = objectMapper.readTree(resA).path("data").path("affectedBatches").get(0).path("batchId").asLong();

        // Hospital B sees empty inventory & empty ledger
        mockMvc.perform(get("/api/v1/inventory/batches")
                        .header("Authorization", "Bearer " + pharmBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));

        mockMvc.perform(get("/api/v1/ledger/movements")
                        .header("Authorization", "Bearer " + pharmBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));

        // Hospital B querying Hospital A explicitly is denied
        mockMvc.perform(get("/api/v1/inventory/batches")
                        .param("hospitalId", String.valueOf(hospitalA.getId()))
                        .header("Authorization", "Bearer " + pharmBToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"));

        // Hospital B attempting adjustment on Hospital A batch is denied
        var crossAdjust = new InventoryDtos.StockAdjustmentRequest(batchAId, -10, "Cross-tenant attempt", "X");
        mockMvc.perform(post("/api/v1/inventory/adjustments")
                        .header("Authorization", "Bearer " + pharmBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(crossAdjust)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"));

        // Network admin cannot mutate hospital physical stock directly
        mockMvc.perform(post("/api/v1/inventory/opening-stock")
                        .header("Authorization", "Bearer " + networkToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(openA)))
                .andExpect(status().isForbidden());

        // Expired batch write-off works only for expired batch and writes EXPIRED_WRITE_OFF ledger
        InventoryBatch expiredBatch = new InventoryBatch();
        expiredBatch.setHospitalId(hospitalA.getId());
        expiredBatch.setMedicineId(medicine.getId());
        expiredBatch.setBatchNumber("BATCH-EXP-OLD");
        expiredBatch.setSupplierName("Old Supplier");
        expiredBatch.setManufacturerName("Old Mfg");
        expiredBatch.setManufactureDate(today.minusYears(1));
        expiredBatch.setExpiryDate(today.minusDays(5));
        expiredBatch.setInitialQuantity(25);
        expiredBatch.setQuantityOnHand(25);
        expiredBatch.setUnitCost(new BigDecimal("4.00"));
        expiredBatch.setStatus(BatchStatus.ACTIVE);
        expiredBatch = batchRepository.save(expiredBatch);

        // Consuming expired batch directly is blocked
        var consumeExp = new InventoryDtos.ConsumptionRequest(medicine.getId(), expiredBatch.getId(), 5, "OPD", null);
        mockMvc.perform(post("/api/v1/inventory/consumption")
                        .header("Authorization", "Bearer " + pharmAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(consumeExp)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("EXPIRED_BATCH_PROHIBITED"));

        // Write off expired batch succeeds and zeroes balance
        mockMvc.perform(post("/api/v1/inventory/batches/" + expiredBatch.getId() + "/write-off-expired")
                        .param("reason", "Expired destruction protocol")
                        .header("Authorization", "Bearer " + pharmAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.movementType").value("EXPIRED_WRITE_OFF"))
                .andExpect(jsonPath("$.data.totalQuantityChanged").value(-25));

        InventoryBatch writtenOff = batchRepository.findById(expiredBatch.getId()).orElseThrow();
        assertThat(writtenOff.getQuantityOnHand()).isZero();
        assertThat(writtenOff.getStatus()).isEqualTo(BatchStatus.EXPIRED);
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
        u.setActive(true);
        return userRepository.save(u);
    }
}
