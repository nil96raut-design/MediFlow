package com.mediflow.transfer;

import com.fasterxml.jackson.databind.JsonNode;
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
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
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
import org.springframework.test.web.servlet.MvcResult;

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
class RedistributionAndTransferIntegrationTest {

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
    private Medicine med;
    private InventoryBatch donorBatch1;
    private InventoryBatch donorBatch2;
    private String netToken;
    private String donorAdminToken;
    private String donorPharmToken;
    private String receiverAdminToken;
    private String receiverPharmToken;

    @BeforeEach
    void setUp() {
        cleanAll();

        donorHosp = saveHospital("HOSP-DON", "Donor Hub", "28.459500", "77.026600");
        receiverHosp = saveHospital("HOSP-REC", "Receiver General", "28.613900", "77.209000");

        User netAdmin = saveUser(null, "net-tr@med.test", UserRole.NETWORK_ADMIN);
        User dAdmin = saveUser(donorHosp.getId(), "dadmin@med.test", UserRole.HOSPITAL_ADMIN);
        User dPharm = saveUser(donorHosp.getId(), "dpharm@med.test", UserRole.PHARMACIST);
        User rAdmin = saveUser(receiverHosp.getId(), "radmin@med.test", UserRole.HOSPITAL_ADMIN);
        User rPharm = saveUser(receiverHosp.getId(), "rpharm@med.test", UserRole.PHARMACIST);

        netToken = jwtService.generateToken(netAdmin);
        donorAdminToken = jwtService.generateToken(dAdmin);
        donorPharmToken = jwtService.generateToken(dPharm);
        receiverAdminToken = jwtService.generateToken(rAdmin);
        receiverPharmToken = jwtService.generateToken(rPharm);

        med = new Medicine();
        med.setMedicineCode("MED-TR-AMOX");
        med.setGenericName("Amoxicillin");
        med.setBrandName("Moxikind");
        med.setDosageForm("CAPSULE");
        med.setStrength("500mg");
        med.setUnitOfMeasure("CAPSULES");
        med.setCategory("Antibiotic");
        med.setStorageType(StorageType.AMBIENT);
        med.setDefaultSafetyStockQty(50);
        med.setMinShelfLifeDays(15);
        med = medicineRepository.save(med);

        LocalDate today = LocalDate.now(clock);
        // Donor holds 2 eligible FEFO batches (30 exp +40d, 70 exp +120d -> 100 total, 50 safety -> 50 surplus)
        // plus 1 expired batch (40 qty) which MUST NEVER transfer!
        donorBatch1 = saveBatch(donorHosp.getId(), med.getId(), "B-DON-FEFO1", today.minusMonths(2), today.plusDays(40), 30);
        donorBatch2 = saveBatch(donorHosp.getId(), med.getId(), "B-DON-FEFO2", today.minusMonths(1), today.plusDays(120), 70);
        saveBatch(donorHosp.getId(), med.getId(), "B-DON-EXPIRED", today.minusYears(1), today.minusDays(2), 40);

        // Receiver holds only 10 units (< 50 safety) -> deficit = 40
        saveBatch(receiverHosp.getId(), med.getId(), "B-REC-LOW", today.minusMonths(1), today.plusDays(90), 10);
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    @Test
    void fullRedistributionToPartialAndFinalReceiptWorkflowPreservesInventoryInvariants() throws Exception {
        // 1. Generate redistribution recommendations -> MUST NOT modify stock!
        mockMvc.perform(post("/api/v1/redistribution/generate")
                        .header("Authorization", "Bearer " + netToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendationsGenerated").value(1));

        MvcResult recRes = mockMvc.perform(get("/api/v1/redistribution/recommendations")
                        .header("Authorization", "Bearer " + netToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].recommendedQty").value(40))
                .andReturn();

        Long recId = objectMapper.readTree(recRes.getResponse().getContentAsString())
                .path("data").get(0).path("id").asLong();

        assertThat(batchRepository.findById(donorBatch1.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(30);
        assertThat(batchRepository.findById(donorBatch2.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(70);

        // 2. Create request from recommendation with Idempotency-Key -> STILL no stock deduction; retry returns same transfer
        var createReq = new TransferDtos.CreateTransferRequest(
                recId, donorHosp.getId(), receiverHosp.getId(), med.getId(),
                40, null, "Cover emergency ward shortage", null
        );
        MvcResult create1 = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .header("Idempotency-Key", "idem-create-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andReturn();

        JsonNode createdData = objectMapper.readTree(create1.getResponse().getContentAsString()).path("data");
        Long transferId = createdData.path("id").asLong();
        String transferNumber = createdData.path("transferNumber").asText();

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .header("Idempotency-Key", "idem-create-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.transferNumber").value(transferNumber));
        assertThat(transferRepository.count()).isEqualTo(1);

        // 3. Receiver admin & donor pharmacist forbidden from approving; Donor Hospital Admin approves (STILL 0 stock change!)
        mockMvc.perform(post("/api/v1/transfers/" + transferId + "/approve")
                        .header("Authorization", "Bearer " + receiverAdminToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/transfers/" + transferId + "/approve")
                        .header("Authorization", "Bearer " + donorPharmToken))
                .andExpect(status().isForbidden());

        MvcResult approveRes = mockMvc.perform(post("/api/v1/transfers/" + transferId + "/approve")
                        .header("Authorization", "Bearer " + donorAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.qrPayload.trackingCode").isNotEmpty())
                .andExpect(jsonPath("$.data.qrPayload.trackingPath").isNotEmpty())
                .andReturn();

        String trackingCode = objectMapper.readTree(approveRes.getResponse().getContentAsString())
                .path("data").path("qrPayload").path("trackingCode").asText();
        assertThat(trackingCode).startsWith("MFT-");
        assertThat(trackingCode).doesNotContain("Amoxicillin").doesNotContain("40").doesNotContain("Donor");

        assertThat(batchRepository.findById(donorBatch1.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(30);
        assertThat(batchRepository.findById(donorBatch2.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(70);

        // 4. Donor Pharmacist dispatches 40 -> FEFO deducts 30 from B-DON-FEFO1 (now 0 DEPLETED) & 10 from B-DON-FEFO2 (now 60)
        MvcResult dispatchRes = mockMvc.perform(post("/api/v1/transfers/" + transferId + "/dispatch")
                        .header("Authorization", "Bearer " + donorPharmToken)
                        .header("Idempotency-Key", "idem-dispatch-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISPATCHED"))
                .andExpect(jsonPath("$.data.dispatchedQty").value(40))
                .andExpect(jsonPath("$.data.allocatedBatches", hasSize(2)))
                .andReturn();

        JsonNode qrNode = objectMapper.readTree(dispatchRes.getResponse().getContentAsString())
                .path("data").path("qrPayload");
        String qrToken = qrNode.path("qrToken").asText();
        String qrSig = qrNode.path("signature").asText();

        assertThat(batchRepository.findById(donorBatch1.getId()).orElseThrow().getQuantityOnHand()).isZero();
        assertThat(batchRepository.findById(donorBatch1.getId()).orElseThrow().getStatus()).isEqualTo(BatchStatus.DEPLETED);
        assertThat(batchRepository.findById(donorBatch2.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(60);

        // Cannot cancel once DISPATCHED
        mockMvc.perform(post("/api/v1/transfers/" + transferId + "/cancel")
                        .header("Authorization", "Bearer " + donorAdminToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INVALID_STATE_TRANSITION"));

        // Tampered QR signature rejected
        var badQr = new TransferDtos.VerifyQrRequest(null, transferNumber, qrToken, "tampered-signature", null, null, null);
        mockMvc.perform(post("/api/v1/transfers/verify-qr")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badQr)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("QR_SIGNATURE_INVALID"));

        // 5. Record PARTIAL receipt (25 of 40) -> transitions DISPATCHED -> PARTIALLY_RECEIVED; credits +25 to receiver
        var partialReq = new TransferDtos.ReceiveTransferRequest(25, null, null, "First carton arrived", null);
        mockMvc.perform(post("/api/v1/transfers/" + transferId + "/receive")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .header("Idempotency-Key", "idem-rcpt-partial-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(partialReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.data.receivedQty").value(25))
                .andExpect(jsonPath("$.data.remainingQty").value(15));

        // Replaying partial receipt with same Idempotency-Key does not double-credit receiver
        mockMvc.perform(post("/api/v1/transfers/" + transferId + "/receive")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .header("Idempotency-Key", "idem-rcpt-partial-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(partialReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.receivedQty").value(25));

        // Attempting to over-receive (20 > 15 remaining) rejected cleanly
        var overReq = new TransferDtos.ReceiveTransferRequest(20, null, null, null, null);
        mockMvc.perform(post("/api/v1/transfers/" + transferId + "/receive")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(overReq)))
                .andExpect(status().isBadRequest());

        // 6. Final receipt via QR verification (remaining 15) -> PARTIALLY_RECEIVED -> RECEIVED
        var finalQr = new TransferDtos.VerifyQrRequest(null, transferNumber, qrToken, qrSig, 15, "Final carton verified", null);
        mockMvc.perform(post("/api/v1/transfers/verify-qr")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(finalQr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receivedQty").value(40))
                .andExpect(jsonPath("$.data.remainingQty").value(0));

        // Duplicate QR verification after RECEIVED rejected with 409 QR_ALREADY_VERIFIED
        mockMvc.perform(post("/api/v1/transfers/verify-qr")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(finalQr)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("QR_ALREADY_VERIFIED"));

        // Verify receiver total usable stock = initial 10 + 40 received = 50, and ledger entries balanced
        int receiverTotal = batchRepository.findAll().stream()
                .filter(b -> b.getHospitalId().equals(receiverHosp.getId()))
                .mapToInt(InventoryBatch::getQuantityOnHand)
                .sum();
        assertThat(receiverTotal).isEqualTo(50);

        long dispatchMoves = movementRepository.findAll().stream()
                .filter(m -> m.getMovementType() == MovementType.TRANSFER_DISPATCH_OUT).count();
        long receiptMoves = movementRepository.findAll().stream()
                .filter(m -> m.getMovementType() == MovementType.TRANSFER_RECEIPT_IN).count();
        int netReceivedDelta = movementRepository.findAll().stream()
                .filter(m -> m.getMovementType() == MovementType.TRANSFER_RECEIPT_IN)
                .mapToInt(m -> m.getQuantityDelta())
                .sum();
        assertThat(dispatchMoves).isEqualTo(2);
        assertThat(receiptMoves).isEqualTo(3); // 25 on B-DON-FEFO1, then 5 on B-DON-FEFO1 + 10 on B-DON-FEFO2
        assertThat(netReceivedDelta).isEqualTo(40);
    }

    @Test
    void rejectsViolatingSafetyReserveAndSupportsRejectAndCancelBeforeDispatch() throws Exception {
        // Request 80 (exceeds donor surplus of 50 -> would violate 50 safety reserve!)
        var unsafeReq = new TransferDtos.CreateTransferRequest(
                null, donorHosp.getId(), receiverHosp.getId(), med.getId(), 80, null, "Too big", null
        );
        MvcResult r1 = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unsafeReq)))
                .andExpect(status().isCreated())
                .andReturn();
        Long unsafeId = objectMapper.readTree(r1.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/v1/transfers/" + unsafeId + "/approve")
                        .header("Authorization", "Bearer " + donorAdminToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("SAFETY_STOCK_VIOLATION"));

        // Reject unsafe request
        mockMvc.perform(post("/api/v1/transfers/" + unsafeId + "/reject")
                        .header("Authorization", "Bearer " + donorAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Would breach donor protected safety stock\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));

        // Eligible request approved then cancelled before dispatch -> 0 stock mutation
        var safeReq = new TransferDtos.CreateTransferRequest(
                null, donorHosp.getId(), receiverHosp.getId(), med.getId(), 20, null, "Routine buffer", null
        );
        MvcResult r2 = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(safeReq)))
                .andExpect(status().isCreated())
                .andReturn();
        Long safeId = objectMapper.readTree(r2.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/v1/transfers/" + safeId + "/approve")
                        .header("Authorization", "Bearer " + donorAdminToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/transfers/" + safeId + "/cancel")
                        .header("Authorization", "Bearer " + receiverAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Local purchase arrived\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        assertThat(batchRepository.findById(donorBatch1.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(30);
    }

    @Test
    void opaqueTrackingCodeDispatchAndReceiptVerificationWithHospitalIsolation() throws Exception {
        Hospital thirdHosp = saveHospital("HOSP-3RD", "Unrelated General", "28.40", "77.31");
        String thirdPharmToken = jwtService.generateToken(saveUser(thirdHosp.getId(), "third@med.test", UserRole.PHARMACIST));

        var req = new TransferDtos.CreateTransferRequest(
                null, donorHosp.getId(), receiverHosp.getId(), med.getId(), 20, null, "Opaque tracking test", null
        );
        MvcResult cr = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        Long trfId = objectMapper.readTree(cr.getResponse().getContentAsString()).path("data").path("id").asLong();

        MvcResult app = mockMvc.perform(post("/api/v1/transfers/" + trfId + "/approve")
                        .header("Authorization", "Bearer " + donorAdminToken))
                .andExpect(status().isOk())
                .andReturn();
        String code = objectMapper.readTree(app.getResponse().getContentAsString())
                .path("data").path("qrPayload").path("trackingCode").asText();
        assertThat(code).startsWith("MFT-");

        // Unrelated hospital blocked from resolving opaque code
        mockMvc.perform(get("/api/v1/transfers/track/" + code)
                        .header("Authorization", "Bearer " + thirdPharmToken))
                .andExpect(status().isForbidden());

        // Receiver can resolve opaque code cleanly
        mockMvc.perform(get("/api/v1/transfers/track/" + code)
                        .header("Authorization", "Bearer " + receiverPharmToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        // Mismatched tracking code on dispatch verification rejected
        mockMvc.perform(post("/api/v1/transfers/" + trfId + "/dispatch")
                        .header("Authorization", "Bearer " + donorPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trackingCode\":\"MFT-XXXX-XXXX-XXXX\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("QR_SIGNATURE_INVALID"));

        // Dispatch verified by opaque tracking code -> deducts stock & enables receipt
        mockMvc.perform(post("/api/v1/transfers/track/" + code + "/dispatch")
                        .header("Authorization", "Bearer " + donorPharmToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISPATCHED"))
                .andExpect(jsonPath("$.data.dispatchedQty").value(20));

        // Receipt verified via opaque tracking code (full)
        mockMvc.perform(post("/api/v1/transfers/track/" + code + "/receive")
                        .header("Authorization", "Bearer " + receiverPharmToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\":\"Scanned by browser camera\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receipts", hasSize(1)))
                .andExpect(jsonPath("$.data.receipts[0].verifiedByQr").value(true));

        // Hospitals overview isolation: Network Admin sees 3 hospitals; Third hospital sees 1
        mockMvc.perform(get("/api/v1/hospitals/overview")
                        .header("Authorization", "Bearer " + netToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)));

        mockMvc.perform(get("/api/v1/hospitals/overview")
                        .header("Authorization", "Bearer " + thirdPharmToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].hospitalCode").value("HOSP-3RD"));

        // Reports analytics strictly isolated & reflects 20 received units for Receiver
        mockMvc.perform(get("/api/v1/analytics/reports")
                        .header("Authorization", "Bearer " + receiverPharmToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completedTransfersCount").value(1))
                .andExpect(jsonPath("$.data.totalUnitsReceived").value(20));

        mockMvc.perform(get("/api/v1/analytics/reports")
                        .header("Authorization", "Bearer " + thirdPharmToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completedTransfersCount").value(0));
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

    private Hospital saveHospital(String code, String name, String lat, String lon) {
        Hospital h = new Hospital();
        h.setHospitalCode(code);
        h.setName(name);
        h.setCity("Delhi");
        h.setState("Delhi");
        h.setLatitude(new BigDecimal(lat));
        h.setLongitude(new BigDecimal(lon));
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

    private InventoryBatch saveBatch(Long hospId, Long medId, String batchNo, LocalDate mfg, LocalDate exp, int qty) {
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
        return batchRepository.save(b);
    }
}
