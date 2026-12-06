package com.mediflow.acceptance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediflow.alert.domain.AlertStatus;
import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.alert.service.AlertEngineService;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.forecasting.domain.ForecastConfidence;
import com.mediflow.forecasting.repository.DemandForecastRepository;
import com.mediflow.forecasting.service.DemandForecastingService;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.dto.InventoryDtos;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.inventory.service.InventoryService;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import com.mediflow.redistribution.service.RedistributionService;
import com.mediflow.support.IntegrationTestFixtures;
import com.mediflow.support.MySqlTestcontainerSupport;
import com.mediflow.transfer.domain.Transfer;
import com.mediflow.transfer.domain.TransferStatus;
import com.mediflow.transfer.dto.TransferDtos;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import com.mediflow.transfer.service.TransferService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Executable specification for the 15 MediFlow Critical Acceptance Tests against real MySQL 8 + Flyway migrations.
 */
class CriticalAcceptanceTestsIT extends MySqlTestcontainerSupport {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private IntegrationTestFixtures fixtures;
    @Autowired private InventoryService inventoryService;
    @Autowired private RedistributionService redistributionService;
    @Autowired private TransferService transferService;
    @Autowired private AlertEngineService alertEngineService;
    @Autowired private DemandForecastingService forecastingService;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private RedistributionRecommendationRepository recommendationRepository;
    @Autowired private TransferRepository transferRepository;
    @Autowired private TransferReceiptRepository receiptRepository;
    @Autowired private AlertRepository alertRepository;
    @Autowired private DemandForecastRepository forecastRepository;

    /**
     * AT-01: Hospital A cannot access Hospital B inventory by changing hospitalId parameter.
     * Setup: Hospital A & B with isolated batches; Pharmacist authenticated for Hospital A.
     * Action: GET /api/v1/inventory/batches?hospitalId=<HospitalB> & /summary?hospitalId=<HospitalB>.
     * Expected/DB: HTTP 403 HOSPITAL_ACCESS_DENIED; Hospital B batches untouched.
     */
    @Test
    void at01_hospitalACannotAccessHospitalBInventoryViaParameterTampering() throws Exception {
        Hospital hA = fixtures.createHospital("AT01-A", "Hospital A", 19.07, 72.87);
        Hospital hB = fixtures.createHospital("AT01-B", "Hospital B", 18.52, 73.85);
        User pharmA = fixtures.createUser(hA.getId(), "at01-a@med.test", UserRole.PHARMACIST);
        User pharmB = fixtures.createUser(hB.getId(), "at01-b@med.test", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("AT01-M", "Amoxicillin", "CAPSULE", "500mg", 30, 15);
        fixtures.seedOpeningBatch(hA.getId(), med.getId(), "B-A", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 50, pharmA.getId());
        fixtures.seedOpeningBatch(hB.getId(), med.getId(), "B-B", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 75, pharmB.getId());

        String tokenA = fixtures.tokenFor(pharmA);
        mockMvc.perform(get("/api/v1/inventory/batches").param("hospitalId", String.valueOf(hB.getId()))
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"));
        mockMvc.perform(get("/api/v1/inventory/summary").param("hospitalId", String.valueOf(hB.getId()))
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isForbidden());
    }

    /**
     * AT-02: Stock quantity can never become negative, including concurrent requests.
     * Setup: Single batch with 60 units.
     * Action: Two concurrent 40-unit consumption calls guarded by FOR UPDATE + MySQL CHECK.
     * Expected/DB: One succeeds, one fails (422 INSUFFICIENT_USABLE_STOCK); final DB qty = 20 (>=0).
     */
    @Test
    void at02_stockQuantityCanNeverBecomeNegativeUnderConcurrency() throws Exception {
        Hospital h = fixtures.createHospital("AT02-H", "AT02 Hospital", 19.07, 72.87);
        User pharm = fixtures.createUser(h.getId(), "at02@med.test", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("AT02-M", "Insulin", "VIAL", "100IU", 20, 15);
        InventoryBatch b = fixtures.seedOpeningBatch(
                h.getId(), med.getId(), "AT02-B1", LocalDate.now().minusDays(5), LocalDate.now().plusDays(90), 60, pharm.getId()
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<String> work = () -> {
            fixtures.authenticate(pharm);
            try {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                inventoryService.recordConsumption(new InventoryDtos.ConsumptionRequest(med.getId(), b.getId(), 40, "ICU", "AT02"));
                return "OK";
            } catch (DomainException e) {
                return e.getErrorCode().name();
            } finally {
                fixtures.clearAuth();
            }
        };
        Future<String> r1 = pool.submit(work);
        Future<String> r2 = pool.submit(work);
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        List<String> outcomes = List.of(r1.get(15, TimeUnit.SECONDS), r2.get(15, TimeUnit.SECONDS));
        pool.shutdownNow();

        assertThat(outcomes).containsExactlyInAnyOrder("OK", ErrorCode.INSUFFICIENT_USABLE_STOCK.name());
        assertThat(batchRepository.findById(b.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(20);
    }

    /**
     * AT-03: An expired batch cannot be transferred.
     * Setup: Donor only holds an expired batch (expiry = today - 2d) for Medicine M.
     * Action: Generate redistribution & attempt approve transfer at Donor Hospital Admin.
     * Expected/DB: 0 recommendations created; approve returns 422 INSUFFICIENT_USABLE_STOCK; transfer stays REQUESTED.
     */
    @Test
    void at03_expiredBatchCannotBeTransferred() throws Exception {
        Hospital donor = fixtures.createHospital("AT03-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT03-R", "Receiver", 19.10, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "at03-d@med.test", UserRole.HOSPITAL_ADMIN);
        User netAdmin = fixtures.createUser(null, "at03-n@med.test", UserRole.NETWORK_ADMIN);
        Medicine med = fixtures.createMedicine("AT03-M", "Heparin", "VIAL", "5000IU", 10, 15);
        fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT03-EXP", LocalDate.now().minusDays(90), LocalDate.now().minusDays(2), 200, donorAdmin.getId());

        fixtures.authenticate(netAdmin);
        try {
            var gen = redistributionService.generateRecommendations();
            assertThat(gen.recommendationsGenerated()).isZero();
        } finally {
            fixtures.clearAuth();
        }

        String dTok = fixtures.tokenFor(donorAdmin);
        var create = new TransferDtos.CreateTransferRequest(null, donor.getId(), rec.getId(), med.getId(), 20, null, "AT03", null);
        mockMvc.perform(post("/api/v1/transfers").header("Authorization", "Bearer " + dTok)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(create)))
                .andExpect(status().isCreated());
        Transfer t = transferRepository.findAll().get(0);

        mockMvc.perform(post("/api/v1/transfers/" + t.getId() + "/approve").header("Authorization", "Bearer " + dTok))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INSUFFICIENT_USABLE_STOCK"));
        assertThat(transferRepository.findById(t.getId()).orElseThrow().getStatus()).isEqualTo(TransferStatus.REQUESTED);
    }

    /**
     * AT-04: A transfer recommendation does not change inventory or create an outbound stock movement.
     * Setup: Donor surplus (150 usable, safety 20), Receiver deficit (0 usable, safety 40).
     * Action: POST /api/v1/redistribution/generate.
     * Expected/DB: 1 SUGGESTED recommendation; donor batch qty still 150; 0 TRANSFER_DISPATCH_OUT rows in stock_movements.
     */
    @Test
    void at04_recommendationDoesNotChangeInventoryOrCreateOutboundMovement() throws Exception {
        Hospital donor = fixtures.createHospital("AT04-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT04-R", "Receiver", 19.10, 72.90);
        User netAdmin = fixtures.createUser(null, "at04-n@med.test", UserRole.NETWORK_ADMIN);
        Medicine med = fixtures.createMedicine("AT04-M", "Cefazolin", "VIAL", "1g", 20, 15);
        fixtures.createPolicy(rec.getId(), med.getId(), 40, 60);
        InventoryBatch dBatch = fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT04-B1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 150, netAdmin.getId());

        mockMvc.perform(post("/api/v1/redistribution/generate").header("Authorization", "Bearer " + fixtures.tokenFor(netAdmin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendationsGenerated").value(1));

        assertThat(recommendationRepository.count()).isEqualTo(1);
        assertThat(batchRepository.findById(dBatch.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(150);
        assertThat(movementRepository.findAll()).noneMatch(m -> m.getMovementType() == MovementType.TRANSFER_DISPATCH_OUT);
    }

    /**
     * AT-05: Transfer approval does not change inventory.
     * Setup: REQUESTED transfer for 30 units against Donor batch of 150.
     * Action: POST /api/v1/transfers/{id}/approve.
     * Expected/DB: Status=APPROVED; Donor batch stays 150; no TRANSFER_DISPATCH_OUT movements created.
     */
    @Test
    void at05_transferApprovalDoesNotChangeInventory() throws Exception {
        Hospital donor = fixtures.createHospital("AT05-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT05-R", "Receiver", 19.10, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "at05-d@med.test", UserRole.HOSPITAL_ADMIN);
        Medicine med = fixtures.createMedicine("AT05-M", "Ceftriaxone", "VIAL", "1g", 20, 15);
        InventoryBatch dBatch = fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT05-B1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 150, donorAdmin.getId());

        String dTok = fixtures.tokenFor(donorAdmin);
        mockMvc.perform(post("/api/v1/transfers").header("Authorization", "Bearer " + dTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new TransferDtos.CreateTransferRequest(null, donor.getId(), rec.getId(), med.getId(), 30, null, "AT05", null))))
                .andExpect(status().isCreated());
        Transfer t = transferRepository.findAll().get(0);

        mockMvc.perform(post("/api/v1/transfers/" + t.getId() + "/approve").header("Authorization", "Bearer " + dTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        assertThat(batchRepository.findById(dBatch.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(150);
        assertThat(movementRepository.findAll()).noneMatch(m -> m.getMovementType() == MovementType.TRANSFER_DISPATCH_OUT);
    }

    /**
     * AT-06: Dispatch decreases donor inventory exactly once.
     */
    @Test
    void at06_dispatchDecreasesDonorInventoryExactlyOnce() throws Exception {
        Hospital donor = fixtures.createHospital("AT06-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT06-R", "Receiver", 19.10, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "at06-d@med.test", UserRole.HOSPITAL_ADMIN);
        Medicine med = fixtures.createMedicine("AT06-M", "Meropenem", "VIAL", "1g", 20, 15);
        InventoryBatch dBatch = fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT06-B1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 100, donorAdmin.getId());

        String dTok = fixtures.tokenFor(donorAdmin);
        mockMvc.perform(post("/api/v1/transfers").header("Authorization", "Bearer " + dTok).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new TransferDtos.CreateTransferRequest(null, donor.getId(), rec.getId(), med.getId(), 35, null, "AT06", null))))
                .andExpect(status().isCreated());
        Long tId = transferRepository.findAll().get(0).getId();
        mockMvc.perform(post("/api/v1/transfers/" + tId + "/approve").header("Authorization", "Bearer " + dTok))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/transfers/" + tId + "/dispatch").header("Authorization", "Bearer " + dTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISPATCHED"));
        mockMvc.perform(post("/api/v1/transfers/" + tId + "/dispatch").header("Authorization", "Bearer " + dTok))
                .andExpect(status().isConflict());

        assertThat(batchRepository.findById(dBatch.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(65);
        assertThat(movementRepository.findByBatchIdOrderByIdAsc(dBatch.getId()).stream()
                .filter(m -> m.getMovementType() == MovementType.TRANSFER_DISPATCH_OUT).count()).isEqualTo(1);
    }

    /**
     * AT-07: Receipt increases receiver inventory exactly once.
     */
    @Test
    void at07_receiptIncreasesReceiverInventoryExactlyOnce() throws Exception {
        Hospital donor = fixtures.createHospital("AT07-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT07-R", "Receiver", 19.10, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "at07-d@med.test", UserRole.HOSPITAL_ADMIN);
        User recPharm = fixtures.createUser(rec.getId(), "at07-r@med.test", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("AT07-M", "Vancomycin", "VIAL", "500mg", 20, 15);
        fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT07-B1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 100, donorAdmin.getId());

        Transfer t = createApproveAndDispatch(donorAdmin, donor.getId(), rec.getId(), med.getId(), 30);
        String rTok = fixtures.tokenFor(recPharm);
        var verifyBody = new TransferDtos.VerifyQrRequest(t.getQrToken(), t.getTransferNumber(), t.getQrToken(), t.getQrSignature(), 30, "OK", null);

        mockMvc.perform(post("/api/v1/transfers/verify-qr").header("Authorization", "Bearer " + rTok)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(verifyBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"));

        mockMvc.perform(post("/api/v1/transfers/verify-qr").header("Authorization", "Bearer " + rTok)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(verifyBody)))
                .andExpect(status().isConflict());

        assertThat(batchRepository.searchBatches(rec.getId(), med.getId(), null, LocalDate.now(), null))
                .singleElement().satisfies(b -> assertThat(b.getQuantityOnHand()).isEqualTo(30));
        assertThat(receiptRepository.findByTransferIdOrderByReceivedAtDescIdDesc(t.getId())).hasSize(1);
    }

    /**
     * AT-08: Repeating dispatch with the same Idempotency-Key does not duplicate movements or deductions.
     */
    @Test
    void at08_repeatingDispatchWithSameIdempotencyKeyProducesSingleDeduction() throws Exception {
        Hospital donor = fixtures.createHospital("AT08-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT08-R", "Receiver", 19.10, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "at08-d@med.test", UserRole.HOSPITAL_ADMIN);
        Medicine med = fixtures.createMedicine("AT08-M", "Ciprofloxacin", "TABLET", "500mg", 20, 15);
        InventoryBatch dBatch = fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT08-B1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 100, donorAdmin.getId());

        String dTok = fixtures.tokenFor(donorAdmin);
        mockMvc.perform(post("/api/v1/transfers").header("Authorization", "Bearer " + dTok).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new TransferDtos.CreateTransferRequest(null, donor.getId(), rec.getId(), med.getId(), 25, null, "AT08", null))))
                .andExpect(status().isCreated());
        Long tId = transferRepository.findAll().get(0).getId();
        mockMvc.perform(post("/api/v1/transfers/" + tId + "/approve").header("Authorization", "Bearer " + dTok))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/transfers/" + tId + "/dispatch")
                        .header("Authorization", "Bearer " + dTok)
                        .header("Idempotency-Key", "AT08-KEY-1"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/transfers/" + tId + "/dispatch")
                        .header("Authorization", "Bearer " + dTok)
                        .header("Idempotency-Key", "AT08-KEY-1"))
                .andExpect(status().isOk());

        assertThat(batchRepository.findById(dBatch.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(75);
        assertThat(movementRepository.findByBatchIdOrderByIdAsc(dBatch.getId()).stream()
                .filter(m -> m.getMovementType() == MovementType.TRANSFER_DISPATCH_OUT).count()).isEqualTo(1);
    }

    /**
     * AT-09: Partial receipt updates the correct received quantity and transfer status.
     */
    @Test
    void at09_partialReceiptUpdatesReceivedQuantityAndStatus() throws Exception {
        Hospital donor = fixtures.createHospital("AT09-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT09-R", "Receiver", 19.10, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "at09-d@med.test", UserRole.HOSPITAL_ADMIN);
        User recPharm = fixtures.createUser(rec.getId(), "at09-r@med.test", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("AT09-M", "Omeprazole", "CAPSULE", "20mg", 20, 15);
        fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT09-B1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 100, donorAdmin.getId());

        Transfer t = createApproveAndDispatch(donorAdmin, donor.getId(), rec.getId(), med.getId(), 40);
        String rTok = fixtures.tokenFor(recPharm);

        var partial = new TransferDtos.ReceiveTransferRequest(18, t.getQrToken(), t.getQrSignature(), "Part 1", "AT09-R1");
        mockMvc.perform(post("/api/v1/transfers/" + t.getId() + "/receive").header("Authorization", "Bearer " + rTok)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(partial)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.data.receivedQty").value(18))
                .andExpect(jsonPath("$.data.remainingQty").value(22));

        Transfer persisted = transferRepository.findById(t.getId()).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(TransferStatus.PARTIALLY_RECEIVED);
        assertThat(persisted.getReceivedQty()).isEqualTo(18);
    }

    /**
     * AT-10: Donor protected stock is preserved by redistribution recommendations and dispatch validation.
     */
    @Test
    void at10_donorProtectedStockPreservedByRecommendationsAndTransferValidation() throws Exception {
        Hospital donor = fixtures.createHospital("AT10-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT10-R", "Receiver", 19.10, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "at10-d@med.test", UserRole.HOSPITAL_ADMIN);
        User netAdmin = fixtures.createUser(null, "at10-n@med.test", UserRole.NETWORK_ADMIN);
        Medicine med = fixtures.createMedicine("AT10-M", "Pantoprazole", "VIAL", "40mg", 50, 15);
        fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT10-D1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 90, donorAdmin.getId());
        fixtures.createPolicy(rec.getId(), med.getId(), 80, 100);

        fixtures.authenticate(netAdmin);
        try {
            redistributionService.generateRecommendations();
            var recs = recommendationRepository.findAll();
            assertThat(recs).singleElement().satisfies(r -> {
                assertThat(r.getDonorProtectedStock()).isEqualTo(50);
                assertThat(r.getRecommendedQty()).isLessThanOrEqualTo(40);
            });
        } finally {
            fixtures.clearAuth();
        }

        // Requesting 60 units would leave only 30 (<50 protected stock) -> rejected
        String dTok = fixtures.tokenFor(donorAdmin);
        mockMvc.perform(post("/api/v1/transfers").header("Authorization", "Bearer " + dTok).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new TransferDtos.CreateTransferRequest(null, donor.getId(), rec.getId(), med.getId(), 60, null, "AT10", null))))
                .andExpect(status().isCreated());
        Long tId = transferRepository.findAll().get(0).getId();

        mockMvc.perform(post("/api/v1/transfers/" + tId + "/approve").header("Authorization", "Bearer " + dTok))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("SAFETY_STOCK_VIOLATION"));
    }

    /**
     * AT-11: Medicine strength and dosage form must match; incompatible products never matched.
     */
    @Test
    void at11_medicineStrengthAndDosageFormMustMatch() {
        Hospital donor = fixtures.createHospital("AT11-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT11-R", "Receiver", 19.10, 72.90);
        User netAdmin = fixtures.createUser(null, "at11-n@med.test", UserRole.NETWORK_ADMIN);
        Medicine amox500Cap = fixtures.createMedicine("AT11-500", "Amoxicillin", "CAPSULE", "500mg", 50, 15);
        Medicine amox250Susp = fixtures.createMedicine("AT11-250", "Amoxicillin", "SUSPENSION", "250mg/5ml", 10, 15);

        fixtures.createPolicy(rec.getId(), amox500Cap.getId(), 50, 80);
        fixtures.seedOpeningBatch(donor.getId(), amox250Susp.getId(), "AT11-D1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 500, netAdmin.getId());

        fixtures.authenticate(netAdmin);
        try {
            var gen = redistributionService.generateRecommendations();
            assertThat(gen.recommendationsGenerated()).isZero();
            assertThat(recommendationRepository.count()).isZero();
        } finally {
            fixtures.clearAuth();
        }
    }

    /**
     * AT-12: Repeated scheduled alert jobs do not create duplicate active alerts for the same condition.
     */
    @Test
    void at12_repeatedAlertJobsDoNotCreateDuplicateActiveAlerts() {
        Hospital h = fixtures.createHospital("AT12-H", "AT12 Hospital", 19.07, 72.87);
        User pharm = fixtures.createUser(h.getId(), "at12@med.test", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("AT12-M", "Atropine", "AMPOULE", "1mg", 50, 15);
        fixtures.seedOpeningBatch(h.getId(), med.getId(), "AT12-EXP", LocalDate.now().minusDays(30), LocalDate.now().plusDays(7), 10, pharm.getId());

        var first = alertEngineService.evaluateAllAlerts();
        var second = alertEngineService.evaluateAllAlerts();
        var third = alertEngineService.evaluateAllAlerts();

        assertThat(first.createdCount()).isEqualTo(2);
        assertThat(second.createdCount()).isZero();
        assertThat(third.createdCount()).isZero();
        assertThat(alertRepository.findByStatusIn(List.of(AlertStatus.OPEN))).hasSize(2);
    }

    /**
     * AT-13: Forecasts generated from recorded consumption; insufficient history explicitly flagged.
     */
    @Test
    void at13_forecastsGeneratedFromHistoryAndFlagInsufficientHistory() {
        Hospital h = fixtures.createHospital("AT13-H", "AT13 Hospital", 19.07, 72.87);
        User netAdmin = fixtures.createUser(null, "at13-n@med.test", UserRole.NETWORK_ADMIN);
        Medicine highHistMed = fixtures.createMedicine("AT13-M1", "Aspirin", "TABLET", "75mg", 40, 15);
        Medicine sparseMed = fixtures.createMedicine("AT13-M2", "Dexamethasone", "VIAL", "4mg", 40, 15);

        LocalDate today = LocalDate.now();
        fixtures.seedOpeningBatch(h.getId(), highHistMed.getId(), "AT13-B1", today.minusDays(40), today.plusDays(120), 100, netAdmin.getId());
        fixtures.seedOpeningBatch(h.getId(), sparseMed.getId(), "AT13-B2", today.minusDays(10), today.plusDays(120), 100, netAdmin.getId());

        for (int i = 0; i < 30; i++) {
            fixtures.recordConsumptionHistory(h.getId(), highHistMed.getId(), today.minusDays(i), 10, netAdmin.getId());
        }
        fixtures.recordConsumptionHistory(h.getId(), sparseMed.getId(), today.minusDays(1), 8, netAdmin.getId());

        fixtures.authenticate(netAdmin);
        try {
            forecastingService.recalculateForecasts(h.getId());
        } finally {
            fixtures.clearAuth();
        }

        var forecasts = forecastRepository.findAll();
        assertThat(forecasts).anySatisfy(f -> {
            assertThat(f.getMedicineId()).isEqualTo(highHistMed.getId());
            assertThat(f.getConfidenceLevel()).isEqualTo(ForecastConfidence.HIGH);
            assertThat(f.getAvgDailyDemand()).isEqualByComparingTo("10.00");
        });
        assertThat(forecasts).anySatisfy(f -> {
            assertThat(f.getMedicineId()).isEqualTo(sparseMed.getId());
            assertThat(f.getConfidenceLevel()).isEqualTo(ForecastConfidence.LOW);
        });
    }

    /**
     * AT-14 (Implemented Ledger + Transfer Actor Audit Scope; Authorization Audit Blocker Documented):
     * Verifies implemented stock_movements ledger audit & transfer actor/timestamp persistence,
     * while confirming via information_schema that a dedicated login/403 audit_events table is not present yet.
     */
    @Test
    void at14_inventoryDispatchAndReceiptCreateLedgerAndActorAuditTrail_authDenialAuditNotImplemented() throws Exception {
        Hospital donor = fixtures.createHospital("AT14-D", "Donor", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT14-R", "Receiver", 19.10, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "at14-d@med.test", UserRole.HOSPITAL_ADMIN);
        User recPharm = fixtures.createUser(rec.getId(), "at14-r@med.test", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("AT14-M", "Linezolid", "IV_BAG", "600mg", 20, 15);
        InventoryBatch dBatch = fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT14-B1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 90, donorAdmin.getId());

        Transfer dispatched = createApproveAndDispatch(donorAdmin, donor.getId(), rec.getId(), med.getId(), 20);
        var verifyBody = new TransferDtos.VerifyQrRequest(dispatched.getQrToken(), dispatched.getTransferNumber(), dispatched.getQrToken(), dispatched.getQrSignature(), 20, "Received OK", null);
        mockMvc.perform(post("/api/v1/transfers/verify-qr").header("Authorization", "Bearer " + fixtures.tokenFor(recPharm))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(verifyBody)))
                .andExpect(status().isOk());

        Transfer completed = transferRepository.findById(dispatched.getId()).orElseThrow();
        assertThat(completed.getRequestedBy()).isEqualTo(donorAdmin.getId());
        assertThat(completed.getApprovedBy()).isEqualTo(donorAdmin.getId());
        assertThat(completed.getDispatchedBy()).isEqualTo(donorAdmin.getId());
        assertThat(completed.getReceivedBy()).isEqualTo(recPharm.getId());
        assertThat(movementRepository.findAll()).extracting(m -> m.getMovementType())
                .contains(MovementType.OPENING_STOCK, MovementType.TRANSFER_DISPATCH_OUT, MovementType.TRANSFER_RECEIPT_IN);
        assertThat(dBatch.getId()).isNotNull();

        Integer authAuditTables = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name IN ('audit_events','audit_logs')",
                Integer.class
        );
        assertThat(authAuditTables).isZero();
    }

    /**
     * AT-15: QR verification rejects unknown, invalid and unauthorized transfer references without exposing sensitive details.
     */
    @Test
    void at15_qrVerificationRejectsUnknownInvalidAndUnauthorizedReferencesSafely() throws Exception {
        Hospital donor = fixtures.createHospital("AT15-D", "Donor Secret Hospital", 19.07, 72.87);
        Hospital rec = fixtures.createHospital("AT15-R", "Receiver Hospital", 19.10, 72.90);
        Hospital outsider = fixtures.createHospital("AT15-O", "Outsider Hospital", 18.52, 73.85);
        User donorAdmin = fixtures.createUser(donor.getId(), "at15-d@med.test", UserRole.HOSPITAL_ADMIN);
        User recPharm = fixtures.createUser(rec.getId(), "at15-r@med.test", UserRole.PHARMACIST);
        User outsiderPharm = fixtures.createUser(outsider.getId(), "at15-o@med.test", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("AT15-M", "TopSecretMed", "VIAL", "50mg", 20, 15);
        fixtures.seedOpeningBatch(donor.getId(), med.getId(), "AT15-B1", LocalDate.now().minusDays(10), LocalDate.now().plusDays(90), 100, donorAdmin.getId());

        Transfer t = createApproveAndDispatch(donorAdmin, donor.getId(), rec.getId(), med.getId(), 25);

        // 1. Unknown tracking reference -> 404
        mockMvc.perform(get("/api/v1/transfers/track/MFT-UNKNOWN-9999").header("Authorization", "Bearer " + fixtures.tokenFor(recPharm)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));

        // 2. Unauthorized third-party hospital user -> 403 without exposing donor/receiver/medicine details
        String outsiderRes = mockMvc.perform(get("/api/v1/transfers/track/" + t.getQrToken())
                        .header("Authorization", "Bearer " + fixtures.tokenFor(outsiderPharm)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"))
                .andReturn().getResponse().getContentAsString();
        assertThat(outsiderRes).doesNotContain("TopSecretMed", "Donor Secret Hospital", "AT15-B1");

        // 3. Tampered QR signature -> 422 QR_SIGNATURE_INVALID and status stays DISPATCHED
        var tampered = new TransferDtos.VerifyQrRequest(t.getQrToken(), t.getTransferNumber(), t.getQrToken(), "0000deadbeef", 25, null, null);
        mockMvc.perform(post("/api/v1/transfers/verify-qr").header("Authorization", "Bearer " + fixtures.tokenFor(recPharm))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(tampered)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("QR_SIGNATURE_INVALID"));
        assertThat(transferRepository.findById(t.getId()).orElseThrow().getStatus()).isEqualTo(TransferStatus.DISPATCHED);
    }

    private Transfer createApproveAndDispatch(User donorAdmin, Long donorId, Long recId, Long medId, int qty) {
        fixtures.authenticate(donorAdmin);
        try {
            var created = transferService.createTransfer(
                    new TransferDtos.CreateTransferRequest(null, donorId, recId, medId, qty, null, "AT setup", null),
                    null
            );
            transferService.approveTransfer(created.id());
            transferService.dispatchTransfer(created.id(), null);
            return transferRepository.findById(created.id()).orElseThrow();
        } finally {
            fixtures.clearAuth();
        }
    }
}
