package com.mediflow.common.bootstrap;

import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.alert.service.AlertEngineService;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.repository.DemandForecastRepository;
import com.mediflow.forecasting.service.DemandForecastingService;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.redistribution.domain.RecommendationStatus;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import com.mediflow.redistribution.service.RedistributionService;
import com.mediflow.transfer.domain.TransferStatus;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import com.mediflow.transfer.service.TransferQrSigner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class DemoDataSeederIntegrationTest {

    @Autowired private HospitalRepository hospitalRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private MedicineRepository medicineRepository;
    @Autowired private InventoryBatchRepository batchRepository;
    @Autowired private StockMovementRepository movementRepository;
    @Autowired private DailyConsumptionRepository consumptionRepository;
    @Autowired private HospitalMedicinePolicyRepository policyRepository;
    @Autowired private AlertRepository alertRepository;
    @Autowired private DemandForecastRepository forecastRepository;
    @Autowired private RedistributionRecommendationRepository recommendationRepository;
    @Autowired private TransferRepository transferRepository;
    @Autowired private TransferBatchAllocationRepository allocationRepository;
    @Autowired private TransferReceiptRepository receiptRepository;
    @Autowired private AlertEngineService alertEngineService;
    @Autowired private DemandForecastingService forecastingService;
    @Autowired private RedistributionService redistributionService;
    @Autowired private TransferQrSigner qrSigner;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private Clock clock;

    @BeforeEach
    void cleanBefore() {
        cleanAll();
    }

    @AfterEach
    void cleanAfter() {
        cleanAll();
    }

    @Test
    void seedsThreeHospitals105DaysConsumptionForecastsShortageSurplusCompletedAndPendingTransfers() {
        DemoDataSeeder seeder = new DemoDataSeeder(
                hospitalRepository,
                userRepository,
                medicineRepository,
                batchRepository,
                movementRepository,
                consumptionRepository,
                alertEngineService,
                forecastingService,
                redistributionService,
                transferRepository,
                allocationRepository,
                receiptRepository,
                qrSigner,
                passwordEncoder,
                clock,
                true,
                "TestSeedPass#2026"
        );

        seeder.run();
        // Second invocation is idempotent
        seeder.run();

        assertThat(hospitalRepository.count()).isEqualTo(3);
        assertThat(userRepository.count()).isEqualTo(8);
        assertThat(medicineRepository.count()).isEqualTo(5);

        // Verify 90-120 day (specifically 105 days) consumption span seeded deterministically
        LocalDate minDate = consumptionRepository.findAll().stream()
                .map(c -> c.getConsumptionDate())
                .min(LocalDate::compareTo)
                .orElseThrow();
        LocalDate maxDate = consumptionRepository.findAll().stream()
                .map(c -> c.getConsumptionDate())
                .max(LocalDate::compareTo)
                .orElseThrow();
        long daySpan = java.time.temporal.ChronoUnit.DAYS.between(minDate, maxDate) + 1;
        assertThat(daySpan).isBetween(90L, 120L);

        assertThat(forecastRepository.count()).isGreaterThanOrEqualTo(5);
        assertThat(alertRepository.count()).isGreaterThanOrEqualTo(3);
        assertThat(recommendationRepository.findAll().stream()
                .filter(r -> r.getStatus() == RecommendationStatus.SUGGESTED)
                .count()).isGreaterThanOrEqualTo(2);

        // Completed demo transfer and pending demo transfer both seeded
        assertThat(transferRepository.findAll().stream()
                .filter(t -> t.getStatus() == TransferStatus.RECEIVED).count()).isEqualTo(1);
        assertThat(transferRepository.findAll().stream()
                .filter(t -> t.getStatus() == TransferStatus.REQUESTED).count()).isEqualTo(1);

        // Verify strict inventory consistency: every batch balance equals cumulative ledger sum
        for (InventoryBatch batch : batchRepository.findAll()) {
            int ledgerSum = movementRepository.findByBatchIdOrderByIdAsc(batch.getId()).stream()
                    .mapToInt(StockMovement::getQuantityDelta)
                    .sum();
            assertThat(ledgerSum)
                    .as("Ledger parity for batch %s", batch.getBatchNumber())
                    .isEqualTo(batch.getQuantityOnHand());
        }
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
}
