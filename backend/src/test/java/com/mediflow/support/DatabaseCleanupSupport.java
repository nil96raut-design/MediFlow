package com.mediflow.support;

import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.forecasting.repository.DemandForecastRepository;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.repository.StockMovementRepository;
import com.mediflow.redistribution.repository.RedistributionRecommendationRepository;
import com.mediflow.transfer.repository.TransferBatchAllocationRepository;
import com.mediflow.transfer.repository.TransferReceiptRepository;
import com.mediflow.transfer.repository.TransferRepository;
import org.springframework.stereotype.Component;

/**
 * Deletes relational rows in strict child-to-parent order while preserving
 * Flyway schema history and database constraints across integration tests.
 */
@Component
public class DatabaseCleanupSupport {

    private final TransferReceiptRepository receiptRepository;
    private final TransferBatchAllocationRepository allocationRepository;
    private final TransferRepository transferRepository;
    private final RedistributionRecommendationRepository recommendationRepository;
    private final DemandForecastRepository forecastRepository;
    private final HospitalMedicinePolicyRepository policyRepository;
    private final AlertRepository alertRepository;
    private final DailyConsumptionRepository consumptionRepository;
    private final StockMovementRepository movementRepository;
    private final InventoryBatchRepository batchRepository;
    private final MedicineRepository medicineRepository;
    private final UserRepository userRepository;
    private final HospitalRepository hospitalRepository;

    public DatabaseCleanupSupport(
            TransferReceiptRepository receiptRepository,
            TransferBatchAllocationRepository allocationRepository,
            TransferRepository transferRepository,
            RedistributionRecommendationRepository recommendationRepository,
            DemandForecastRepository forecastRepository,
            HospitalMedicinePolicyRepository policyRepository,
            AlertRepository alertRepository,
            DailyConsumptionRepository consumptionRepository,
            StockMovementRepository movementRepository,
            InventoryBatchRepository batchRepository,
            MedicineRepository medicineRepository,
            UserRepository userRepository,
            HospitalRepository hospitalRepository
    ) {
        this.receiptRepository = receiptRepository;
        this.allocationRepository = allocationRepository;
        this.transferRepository = transferRepository;
        this.recommendationRepository = recommendationRepository;
        this.forecastRepository = forecastRepository;
        this.policyRepository = policyRepository;
        this.alertRepository = alertRepository;
        this.consumptionRepository = consumptionRepository;
        this.movementRepository = movementRepository;
        this.batchRepository = batchRepository;
        this.medicineRepository = medicineRepository;
        this.userRepository = userRepository;
        this.hospitalRepository = hospitalRepository;
    }

    public void cleanAll() {
        receiptRepository.deleteAllInBatch();
        allocationRepository.deleteAllInBatch();
        transferRepository.deleteAllInBatch();
        recommendationRepository.deleteAllInBatch();
        forecastRepository.deleteAllInBatch();
        policyRepository.deleteAllInBatch();
        alertRepository.deleteAllInBatch();
        consumptionRepository.deleteAllInBatch();
        movementRepository.deleteAllInBatch();
        batchRepository.deleteAllInBatch();
        medicineRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
        hospitalRepository.deleteAllInBatch();
    }
}
