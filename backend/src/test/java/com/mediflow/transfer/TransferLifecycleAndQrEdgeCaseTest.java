package com.mediflow.transfer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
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
import com.mediflow.transfer.domain.TransferBatchAllocation;
import com.mediflow.transfer.dto.TransferDtos;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import com.mediflow.transfer.service.TransferQrSigner;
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
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransferLifecycleAndQrEdgeCaseTest {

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

    private Hospital donorHosp;
    private Hospital receiverHosp;
    private Medicine medicine;
    private String donorAdminToken;
    private String donorPharmToken;
    private String receiverPharmToken;

    @BeforeEach
    void setUp() {
        cleanAll();

        donorHosp = saveHospital("HOSP-EDGE-DON", "Edge Donor Hospital");
        receiverHosp = saveHospital("HOSP-EDGE-REC", "Edge Receiver Hospital");

        donorAdminToken = jwtService.generateToken(saveUser(donorHosp.getId(), "eadmin@med.test", UserRole.HOSPITAL_ADMIN));
        donorPharmToken = jwtService.generateToken(saveUser(donorHosp.getId(), "epharm@med.test", UserRole.PHARMACIST));
        receiverPharmToken = jwtService.generateToken(saveUser(receiverHosp.getId(), "rpharm@med.test", UserRole.PHARMACIST));

        medicine = new Medicine();
        medicine.setMedicineCode("MED-EDGE-INS");
        medicine.setGenericName("Insulin Glargine");
        medicine.setBrandName("Lantus");
        medicine.setDosageForm("VIAL");
        medicine.setStrength("100IU/mL");
        medicine.setUnitOfMeasure("VIALS");
        medicine.setCategory("Endocrine");
        medicine.setStorageType(StorageType.COLD_CHAIN);
        medicine.setDefaultSafetyStockQty(50);
        medicine.setMinShelfLifeDays(15);
        medicine = medicineRepository.save(medicine);
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    @Test
    void blocksExpiredBatchesFromApprovalDispatchAndInTransitReceipt() throws Exception {
        LocalDate today = LocalDate.now(clock);
        // Donor holds ONLY an expired batch (200 qty)
        saveBatch(donorHosp.getId(), medicine.getId(), "B-EXP-ONLY", today.minusDays(3), 200);

        var req = new TransferDtos.CreateTransferRequest(
                null, donorHosp.getId(), receiverHosp.getId(), medicine.getId(), 30, null, "Need insulin", null
        );
        MvcResult cr = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        Long expiredOnlyTrfId = objectMapper.readTree(cr.getResponse().getContentAsString()).path("data").path("id").asLong();

        // Cannot approve because expired batch is ineligible
        mockMvc.perform(post("/api/v1/transfers/" + expiredOnlyTrfId + "/approve")
                        .header("Authorization", "Bearer " + donorAdminToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INSUFFICIENT_USABLE_STOCK"));

        // Now add a valid batch (120 qty), create a transfer for 30, approve & dispatch, then simulate expiry in transit
        InventoryBatch validBatch = saveBatch(donorHosp.getId(), medicine.getId(), "B-VALID-TRANSIT", today.plusDays(40), 120);
        MvcResult crValid = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        Long validTrfId = objectMapper.readTree(crValid.getResponse().getContentAsString()).path("data").path("id").asLong();

        MvcResult app = mockMvc.perform(post("/api/v1/transfers/" + validTrfId + "/approve")
                        .header("Authorization", "Bearer " + donorAdminToken))
                .andExpect(status().isOk())
                .andReturn();
        String trackingCode = objectMapper.readTree(app.getResponse().getContentAsString())
                .path("data").path("qrPayload").path("trackingCode").asText();

        // Dispatch using lowercase hyphenless manual code normalization check
        assertThat(TransferQrSigner.normalizeTrackingCode(trackingCode.replace("-", "").toLowerCase()))
                .isEqualTo(trackingCode);

        mockMvc.perform(post("/api/v1/transfers/track/" + trackingCode.toLowerCase().replace("-", "") + "/dispatch")
                        .header("Authorization", "Bearer " + donorPharmToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISPATCHED"));

        assertThat(batchRepository.findById(validBatch.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(90);

        // Simulate batch expiring in transit prior to arrival
        List<TransferBatchAllocation> allocs = allocationRepository.findByTransferIdOrderByExpiryDateAscIdAsc(validTrfId);
        allocs.forEach(a -> {
            a.setExpiryDate(today.minusDays(1));
            allocationRepository.save(a);
        });

        mockMvc.perform(post("/api/v1/transfers/track/" + trackingCode + "/receive")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("EXPIRED_BATCH_PROHIBITED"));

        // Receiver batch count remains zero (expired transit cargo not credited)
        assertThat(batchRepository.findAll().stream()
                .filter(b -> b.getHospitalId().equals(receiverHosp.getId())).count()).isZero();
    }

    @Test
    void blocksDispatchWhenPostApprovalConsumptionErodesSafetyReserve() throws Exception {
        LocalDate today = LocalDate.now(clock);
        // Donor holds 90 active units against 50 safety reserve (40 initial surplus)
        InventoryBatch b = saveBatch(donorHosp.getId(), medicine.getId(), "B-EROSION", today.plusDays(90), 90);

        var req = new TransferDtos.CreateTransferRequest(
                null, donorHosp.getId(), receiverHosp.getId(), medicine.getId(), 30, null, "Pre-erosion request", null
        );
        MvcResult cr = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        Long trfId = objectMapper.readTree(cr.getResponse().getContentAsString()).path("data").path("id").asLong();

        // Approve succeeds cleanly while donor has 40 surplus (and deducts 0 stock)
        mockMvc.perform(post("/api/v1/transfers/" + trfId + "/approve")
                        .header("Authorization", "Bearer " + donorAdminToken))
                .andExpect(status().isOk());

        // Cannot dispatch in REQUESTED already tested; verify consuming 25 units leaves 65 (< 50 + 30)
        var consume = new InventoryDtos.ConsumptionRequest(medicine.getId(), b.getId(), 25, "ICU", "Urgent local usage");
        mockMvc.perform(post("/api/v1/inventory/consumption")
                        .header("Authorization", "Bearer " + donorPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(consume)))
                .andExpect(status().isOk());

        // Subsequent dispatch must fail preserving donor safety stock and zero partial deduction
        mockMvc.perform(post("/api/v1/transfers/" + trfId + "/dispatch")
                        .header("Authorization", "Bearer " + donorPharmToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("SAFETY_STOCK_VIOLATION"));

        assertThat(batchRepository.findById(b.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(65);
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
        u.setPasswordHash(passwordEncoder.encode("FixtureSecret123!"));
        u.setFullName(email);
        u.setRole(role);
        return userRepository.save(u);
    }

    private InventoryBatch saveBatch(Long hospId, Long medId, String batchNo, LocalDate exp, int qty) {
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
        b.setUnitCost(new BigDecimal("20.00"));
        b.setStatus(BatchStatus.ACTIVE);
        return batchRepository.save(b);
    }
}
