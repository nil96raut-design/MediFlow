package com.mediflow.alert;

import com.mediflow.alert.domain.Alert;
import com.mediflow.alert.domain.AlertSeverity;
import com.mediflow.alert.domain.AlertStatus;
import com.mediflow.alert.domain.AlertType;
import com.mediflow.alert.dto.AlertDtos;
import com.mediflow.alert.repository.AlertRepository;
import com.mediflow.alert.service.AlertEngineService;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.support.UnitTestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpiryAlertServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);

    @Mock private AlertRepository alertRepository;
    @Mock private HospitalRepository hospitalRepository;
    @Mock private MedicineRepository medicineRepository;
    @Mock private InventoryBatchRepository batchRepository;
    @Mock private DailyConsumptionRepository consumptionRepository;
    @Mock private HospitalAccessGuard accessGuard;

    private AlertEngineService service;
    private Hospital hospital;
    private Medicine medicine;

    @BeforeEach
    void setUp() {
        service = new AlertEngineService(
                alertRepository, hospitalRepository, medicineRepository,
                batchRepository, consumptionRepository, accessGuard,
                UnitTestFixtures.defaultAppProperties(), FIXED_CLOCK
        );
        hospital = UnitTestFixtures.hospital(1L, "H-1", "City Hospital", 19.07, 72.87);
        medicine = UnitTestFixtures.medicine(10L, "MED-10", "Insulin", "VIAL", "100IU", 50, 15);
    }

    @Test
    void detectsExpiredBatchesExpiringThresholdsAndEstimatedStockoutAlerts() {
        InventoryBatch expiredBatch = UnitTestFixtures.batch(
                100L, 1L, 10L, "B-EXP", TODAY.minusDays(60), TODAY, 20, BatchStatus.ACTIVE
        );
        InventoryBatch highWarnBatch = UnitTestFixtures.batch(
                101L, 1L, 10L, "B-10D", TODAY.minusDays(30), TODAY.plusDays(10), 10, BatchStatus.ACTIVE
        );
        InventoryBatch medWarnBatch = UnitTestFixtures.batch(
                102L, 1L, 10L, "B-30D", TODAY.minusDays(20), TODAY.plusDays(30), 25, BatchStatus.ACTIVE
        );
        InventoryBatch safeBatch = UnitTestFixtures.batch(
                103L, 1L, 10L, "B-90D", TODAY.minusDays(5), TODAY.plusDays(90), 5, BatchStatus.ACTIVE
        );

        when(hospitalRepository.findAll()).thenReturn(List.of(hospital));
        when(medicineRepository.findAll()).thenReturn(List.of(medicine));
        when(batchRepository.findAll()).thenReturn(List.of(expiredBatch, highWarnBatch, medWarnBatch, safeBatch));
        // 40 usable units total across active non-expired (10+25+5=40 < safetyStock=50 -> LOW_STOCK)
        // Plus 14d consumption = 280 -> 20/day -> 2.0d cover <= 5d stockoutRiskDays -> STOCKOUT_RISK
        when(consumptionRepository.searchConsumptions(any(), any(), any(), any()))
                .thenReturn(List.of(UnitTestFixtures.consumption(1L, 10L, TODAY.minusDays(1), 280)));
        when(alertRepository.findByStatusIn(anyList())).thenReturn(List.of());
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(alertRepository.countByStatus(AlertStatus.OPEN)).thenReturn(5L);

        AlertDtos.AlertEvaluationSummary summary = service.evaluateAllAlerts();

        ArgumentCaptor<Alert> savedCaptor = ArgumentCaptor.forClass(Alert.class);
        verify(alertRepository, atLeastOnce()).save(savedCaptor.capture());
        List<Alert> created = savedCaptor.getAllValues();

        assertThat(summary.createdCount()).isEqualTo(5);
        assertThat(created).anyMatch(a -> a.getAlertType() == AlertType.EXPIRED_BATCH
                && a.getSeverity() == AlertSeverity.CRITICAL && "B-EXP".equals(batchTag(a)));
        assertThat(created).anyMatch(a -> a.getAlertType() == AlertType.EXPIRING_SOON
                && a.getSeverity() == AlertSeverity.HIGH && a.getBatchId().equals(101L));
        assertThat(created).anyMatch(a -> a.getAlertType() == AlertType.EXPIRING_SOON
                && a.getSeverity() == AlertSeverity.MEDIUM && a.getBatchId().equals(102L));
        assertThat(created).noneMatch(a -> Long.valueOf(103L).equals(a.getBatchId()));
        assertThat(created).anyMatch(a -> a.getAlertType() == AlertType.LOW_STOCK);
        assertThat(created).anyMatch(a -> a.getAlertType() == AlertType.STOCKOUT_RISK && a.isCalculatedEstimate());
    }

    @Test
    void preventsDuplicateActiveAlertsAndResolvesClearedConditions() {
        InventoryBatch nowHealthyBatch = UnitTestFixtures.batch(
                101L, 1L, 10L, "B-10D", TODAY.minusDays(30), TODAY.plusDays(10), 200, BatchStatus.ACTIVE
        );
        Alert activeExpiring = new Alert();
        ReflectionTestUtils.setField(activeExpiring, "id", 501L);
        activeExpiring.setHospitalId(1L);
        activeExpiring.setMedicineId(10L);
        activeExpiring.setBatchId(101L);
        activeExpiring.setAlertType(AlertType.EXPIRING_SOON);
        activeExpiring.setSeverity(AlertSeverity.HIGH);
        activeExpiring.setStatus(AlertStatus.OPEN);
        activeExpiring.setDedupKey("EXPIRING_SOON:H1:B101");

        Alert staleClearedExpiredAlert = new Alert();
        ReflectionTestUtils.setField(staleClearedExpiredAlert, "id", 502L);
        staleClearedExpiredAlert.setHospitalId(1L);
        staleClearedExpiredAlert.setMedicineId(10L);
        staleClearedExpiredAlert.setBatchId(999L);
        staleClearedExpiredAlert.setAlertType(AlertType.EXPIRED_BATCH);
        staleClearedExpiredAlert.setSeverity(AlertSeverity.CRITICAL);
        staleClearedExpiredAlert.setStatus(AlertStatus.OPEN);
        staleClearedExpiredAlert.setDedupKey("EXPIRED_BATCH:H1:B999");

        when(hospitalRepository.findAll()).thenReturn(List.of(hospital));
        when(medicineRepository.findAll()).thenReturn(List.of(medicine));
        when(batchRepository.findAll()).thenReturn(List.of(nowHealthyBatch));
        when(consumptionRepository.searchConsumptions(any(), any(), any(), any())).thenReturn(List.of());
        when(alertRepository.findByStatusIn(anyList())).thenReturn(List.of(activeExpiring, staleClearedExpiredAlert));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(alertRepository.countByStatus(AlertStatus.OPEN)).thenReturn(1L);

        AlertDtos.AlertEvaluationSummary summary = service.evaluateAllAlerts();

        assertThat(summary.createdCount()).isZero();
        assertThat(summary.updatedCount()).isEqualTo(1);
        assertThat(summary.resolvedCount()).isEqualTo(1);
        assertThat(staleClearedExpiredAlert.getStatus()).isEqualTo(AlertStatus.RESOLVED);
        assertThat(staleClearedExpiredAlert.getResolvedAt()).isNotNull();
    }

    @Test
    void acknowledgesOpenAlertAndRejectsAcknowledgingResolvedAlert() {
        Alert openAlert = new Alert();
        ReflectionTestUtils.setField(openAlert, "id", 88L);
        openAlert.setHospitalId(1L);
        openAlert.setMedicineId(10L);
        openAlert.setAlertType(AlertType.LOW_STOCK);
        openAlert.setSeverity(AlertSeverity.HIGH);
        openAlert.setStatus(AlertStatus.OPEN);
        openAlert.setDedupKey("LOW_STOCK:H1:M10");
        openAlert.setCreatedAt(FIXED_CLOCK.instant());

        when(accessGuard.currentPrincipal()).thenReturn(UnitTestFixtures.principal(7L, UserRole.HOSPITAL_ADMIN, 1L));
        when(alertRepository.findById(88L)).thenReturn(Optional.of(openAlert));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        when(hospitalRepository.findById(1L)).thenReturn(Optional.of(hospital));
        when(medicineRepository.findById(10L)).thenReturn(Optional.of(medicine));

        AlertDtos.AlertResponse ack = service.acknowledgeAlert(88L);
        assertThat(ack.status()).isEqualTo(AlertStatus.ACKNOWLEDGED);
        assertThat(ack.acknowledgedAt()).isEqualTo(FIXED_CLOCK.instant());
        assertThat(openAlert.getAcknowledgedBy()).isEqualTo(7L);

        openAlert.setStatus(AlertStatus.RESOLVED);
        assertThatThrownBy(() -> service.acknowledgeAlert(88L))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);
    }

    private String batchTag(Alert a) {
        return a.getTitle() != null && a.getTitle().contains("B-EXP") ? "B-EXP" : "";
    }
}
