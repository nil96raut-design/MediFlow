package com.mediflow.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.support.IntegrationTestFixtures;
import com.mediflow.support.MySqlTestcontainerSupport;
import com.mediflow.transfer.domain.Transfer;
import com.mediflow.transfer.domain.TransferStatus;
import com.mediflow.transfer.dto.TransferDtos;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import com.mediflow.transfer.service.TransferService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransferWorkflowMySqlIT extends MySqlTestcontainerSupport {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TransferService transferService;
    @Autowired private TransferRepository transferRepository;
    @Autowired private TransferBatchAllocationRepository allocationRepository;
    @Autowired private TransferReceiptRepository receiptRepository;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private IntegrationTestFixtures fixtures;

    @Test
    void enforcesDuplicateIdempotencyKeysAtomicityAndPartialToCompleteReceiptsInMySql() throws Exception {
        Hospital donor = fixtures.createHospital("TRF-DON", "Donor General", 19.07, 72.87);
        Hospital receiver = fixtures.createHospital("TRF-REC", "Receiver General", 19.12, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "trf-da@test.med", UserRole.HOSPITAL_ADMIN);
        User receiverPharm = fixtures.createUser(receiver.getId(), "trf-rp@test.med", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("TRF-MED", "Ceftriaxone", "VIAL", "1g", 20, 15);

        LocalDate today = LocalDate.now();
        InventoryBatch donorBatch = fixtures.seedOpeningBatch(
                donor.getId(), med.getId(), "TRF-B1", today.minusDays(20), today.plusDays(60), 100, donorAdmin.getId()
        );

        String donorToken = fixtures.tokenFor(donorAdmin);
        String receiverToken = fixtures.tokenFor(receiverPharm);

        // 1. Idempotent transfer creation replay
        var createReq = new TransferDtos.CreateTransferRequest(
                null, donor.getId(), receiver.getId(), med.getId(), 40, null, "Need stock", "CREATE-IDEM-1"
        );
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverToken)
                        .header("Idempotency-Key", "CREATE-IDEM-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"));

        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + receiverToken)
                        .header("Idempotency-Key", "CREATE-IDEM-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated());
        assertThat(transferRepository.count()).isEqualTo(1);

        Transfer transfer = transferRepository.findAll().get(0);

        // 2. Approve transfer (stock must remain 100)
        mockMvc.perform(post("/api/v1/transfers/" + transfer.getId() + "/approve")
                        .header("Authorization", "Bearer " + donorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));
        assertThat(batchRepository.findById(donorBatch.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(100);

        // 3. Dispatch with idempotency replay: donor deducted ONCE atomically
        mockMvc.perform(post("/api/v1/transfers/" + transfer.getId() + "/dispatch")
                        .header("Authorization", "Bearer " + donorToken)
                        .header("Idempotency-Key", "DISP-IDEM-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISPATCHED"));

        mockMvc.perform(post("/api/v1/transfers/" + transfer.getId() + "/dispatch")
                        .header("Authorization", "Bearer " + donorToken)
                        .header("Idempotency-Key", "DISP-IDEM-1"))
                .andExpect(status().isOk());

        assertThat(batchRepository.findById(donorBatch.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(60);
        assertThat(allocationRepository.findByTransferIdOrderByExpiryDateAscIdAsc(transfer.getId())).hasSize(1);
        List<StockMovement> dispatchOut = movementRepository.findByBatchIdOrderByIdAsc(donorBatch.getId()).stream()
                .filter(m -> m.getMovementType() == MovementType.TRANSFER_DISPATCH_OUT)
                .toList();
        assertThat(dispatchOut).hasSize(1);
        assertThat(dispatchOut.get(0).getQuantityDelta()).isEqualTo(-40);

        Transfer dispatched = transferRepository.findById(transfer.getId()).orElseThrow();

        // 4. Partial receipt (25) then remaining receipt (15) -> RECEIVED
        var partialReq = new TransferDtos.ReceiveTransferRequest(
                25, dispatched.getQrToken(), dispatched.getQrSignature(), "Part 1", "REC-IDEM-1"
        );
        mockMvc.perform(post("/api/v1/transfers/" + transfer.getId() + "/receive")
                        .header("Authorization", "Bearer " + receiverToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(partialReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.data.receivedQty").value(25));

        var finalReq = new TransferDtos.ReceiveTransferRequest(
                15, dispatched.getQrToken(), dispatched.getQrSignature(), "Part 2", "REC-IDEM-2"
        );
        mockMvc.perform(post("/api/v1/transfers/" + transfer.getId() + "/receive")
                        .header("Authorization", "Bearer " + receiverToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(finalReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receivedQty").value(40));

        assertThat(receiptRepository.findByTransferIdOrderByReceivedAtDescIdDesc(transfer.getId())).hasSize(2);
        List<InventoryBatch> receiverBatches = batchRepository.searchBatches(receiver.getId(), med.getId(), null, today, null);
        assertThat(receiverBatches).singleElement().satisfies(b -> assertThat(b.getQuantityOnHand()).isEqualTo(40));
        assertThat(transferRepository.findById(transfer.getId()).orElseThrow().getStatus()).isEqualTo(TransferStatus.RECEIVED);
    }

    @Test
    void rollsBackFailedDispatchAtomicallyWithoutOrphanedAllocationsOrLedgerEntries() throws Exception {
        Hospital donor = fixtures.createHospital("ATOM-DON", "Atomic Donor", 19.07, 72.87);
        Hospital receiver = fixtures.createHospital("ATOM-REC", "Atomic Receiver", 19.12, 72.90);
        User donorAdmin = fixtures.createUser(donor.getId(), "atom-da@test.med", UserRole.HOSPITAL_ADMIN);
        User receiverPharm = fixtures.createUser(receiver.getId(), "atom-rp@test.med", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("ATOM-MED", "Heparin", "VIAL", "5000IU", 20, 15);
        LocalDate today = LocalDate.now();

        InventoryBatch donorBatch = fixtures.seedOpeningBatch(
                donor.getId(), med.getId(), "ATOM-B1", today.minusDays(15), today.plusDays(90), 80, donorAdmin.getId()
        );

        fixtures.authenticate(donorAdmin);
        Transfer transfer;
        try {
            var created = transferService.createTransfer(
                    new TransferDtos.CreateTransferRequest(
                            null, donor.getId(), receiver.getId(), med.getId(), 50, null, "Urgent", null
                    ),
                    null
            );
            transferService.approveTransfer(created.id());
            transfer = transferRepository.findById(created.id()).orElseThrow();
        } finally {
            fixtures.clearAuth();
        }

        // Wrong expected tracking code fails dispatch AFTER locking/before commit -> 0 allocations, 0 dispatch movements, balance=80
        mockMvc.perform(post("/api/v1/transfers/" + transfer.getId() + "/dispatch")
                        .header("Authorization", "Bearer " + fixtures.tokenFor(donorAdmin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trackingCode\":\"MFT-WRONG-CODE\"}"))
                .andExpect(status().isUnprocessableEntity());

        assertThat(batchRepository.findById(donorBatch.getId()).orElseThrow().getQuantityOnHand()).isEqualTo(80);
        assertThat(allocationRepository.findByTransferIdOrderByExpiryDateAscIdAsc(transfer.getId())).isEmpty();
        assertThat(movementRepository.findByBatchIdOrderByIdAsc(donorBatch.getId())).hasSize(1);
    }
}
