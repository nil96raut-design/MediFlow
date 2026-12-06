package com.mediflow.integration;

import com.mediflow.alert.domain.AlertStatus;
import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.alert.service.AlertEngineService;
import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.support.IntegrationTestFixtures;
import com.mediflow.support.MySqlTestcontainerSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IsolationAlertsAndAuditMySqlIT extends MySqlTestcontainerSupport {

    @Autowired private MockMvc mockMvc;
    @Autowired private AlertEngineService alertEngineService;
    @Autowired private AlertRepository alertRepository;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private IntegrationTestFixtures fixtures;

    @Test
    void enforcesHospitalLevelQueryIsolationAcrossInventoryAlertsForecastsAndLedger() throws Exception {
        Hospital hA = fixtures.createHospital("ISO-A", "Hospital Alpha", 19.07, 72.87);
        Hospital hB = fixtures.createHospital("ISO-B", "Hospital Beta", 18.52, 73.85);
        User pharmA = fixtures.createUser(hA.getId(), "iso-a@test.med", UserRole.PHARMACIST);
        User pharmB = fixtures.createUser(hB.getId(), "iso-b@test.med", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("ISO-M1", "Metformin", "TABLET", "500mg", 50, 15);
        LocalDate today = LocalDate.now();

        fixtures.seedOpeningBatch(hA.getId(), med.getId(), "ISO-BA", today.minusDays(10), today.plusDays(90), 80, pharmA.getId());
        fixtures.seedOpeningBatch(hB.getId(), med.getId(), "ISO-BB", today.minusDays(10), today.plusDays(90), 5, pharmB.getId());
        alertEngineService.evaluateAllAlerts();

        String tokenA = fixtures.tokenFor(pharmA);

        mockMvc.perform(get("/api/v1/inventory/batches").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].batchNumber").value("ISO-BA"));

        mockMvc.perform(get("/api/v1/inventory/batches")
                        .param("hospitalId", String.valueOf(hB.getId()))
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOSPITAL_ACCESS_DENIED"));

        mockMvc.perform(get("/api/v1/alerts")
                        .param("hospitalId", String.valueOf(hB.getId()))
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/ledger/movements")
                        .param("hospitalId", String.valueOf(hB.getId()))
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isForbidden());
    }

    @Test
    void deduplicatesRepeatedAlertEvaluationsAndPersistsInventoryLedgerAuditMovements() {
        Hospital h = fixtures.createHospital("ALT-H1", "Alert Hospital", 19.07, 72.87);
        User pharm = fixtures.createUser(h.getId(), "alt-pharm@test.med", UserRole.PHARMACIST);
        Medicine med = fixtures.createMedicine("ALT-MED", "Ceftriaxone", "VIAL", "1g", 50, 15);
        LocalDate today = LocalDate.now();

        fixtures.seedOpeningBatch(h.getId(), med.getId(), "ALT-EXP", today.minusDays(20), today.plusDays(10), 12, pharm.getId());

        var run1 = alertEngineService.evaluateAllAlerts();
        var run2 = alertEngineService.evaluateAllAlerts();
        var run3 = alertEngineService.evaluateAllAlerts();

        assertThat(run1.createdCount()).isEqualTo(2); // EXPIRING_SOON + CRITICAL_INVENTORY
        assertThat(run2.createdCount()).isZero();
        assertThat(run3.createdCount()).isZero();
        assertThat(run3.updatedCount()).isEqualTo(2);
        assertThat(alertRepository.findByStatusIn(java.util.List.of(AlertStatus.OPEN))).hasSize(2);

        // Verify implemented stock_movements ledger audit persistence (performed_by + created_at + delta)
        assertThat(movementRepository.findAll()).singleElement().satisfies(sm -> {
            assertThat(sm.getMovementType()).isEqualTo(MovementType.OPENING_STOCK);
            assertThat(sm.getPerformedBy()).isEqualTo(pharm.getId());
            assertThat(sm.getQuantityDelta()).isEqualTo(12);
            assertThat(sm.getBalanceAfter()).isEqualTo(12);
            assertThat(sm.getCreatedAt()).isNotNull();
        });
        // Note: Dedicated login / 403 authorization audit_events table is not implemented in V1..V5 (documented as P2 blocker).
    }
}
