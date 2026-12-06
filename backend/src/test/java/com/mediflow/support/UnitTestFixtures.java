package com.mediflow.support;

import com.mediflow.auth.domain.UserRole;
import com.mediflow.catalog.domain.HospitalMedicinePolicy;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.common.config.AppProperties;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Deterministic in-memory entity and config builders for pure backend unit tests.
 */
public final class UnitTestFixtures {

    private UnitTestFixtures() {}

    public static AppProperties defaultAppProperties() {
        return new AppProperties(
                new AppProperties.App("0.1.0-TEST", "unit-test"),
                new AppProperties.Cors(List.of("http://localhost:5173")),
                new AppProperties.Security(
                        "UnitTestJwtSecretKeyMustBeAtLeast32BytesLong!",
                        3600L,
                        "UnitTestQrHmacSecretKeyMustBeAtLeast32Bytes!"
                ),
                new AppProperties.Alerts(false, "0 */5 * * * *", 45, 5, 2.0, 0.25, 1.0, 14),
                new AppProperties.Forecasting("WMA_7_28_V1", 7, 28, 0.7, 0.3, 5, 7, 14, 7, 28),
                new AppProperties.Redistribution(5, 7, 14, 15, 45, 48)
        );
    }

    public static Hospital hospital(Long id, String code, String name, double lat, double lon) {
        Hospital h = new Hospital();
        h.setHospitalCode(code);
        h.setName(name);
        h.setCity("Mumbai");
        h.setState("Maharashtra");
        h.setLatitude(BigDecimal.valueOf(lat));
        h.setLongitude(BigDecimal.valueOf(lon));
        h.setActive(true);
        ReflectionTestUtils.setField(h, "id", id);
        return h;
    }

    public static Medicine medicine(Long id, String code, String genericName, String dosageForm, String strength, int safetyStock, int minShelfLifeDays) {
        Medicine m = new Medicine();
        m.setMedicineCode(code);
        m.setGenericName(genericName);
        m.setBrandName(genericName + "Brand");
        m.setDosageForm(dosageForm);
        m.setStrength(strength);
        m.setUnitOfMeasure("UNITS");
        m.setCategory("Essential");
        m.setStorageType(StorageType.AMBIENT);
        m.setDefaultSafetyStockQty(safetyStock);
        m.setMinShelfLifeDays(minShelfLifeDays);
        m.setActive(true);
        ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    public static InventoryBatch batch(
            Long id,
            Long hospitalId,
            Long medicineId,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            int quantityOnHand,
            BatchStatus status
    ) {
        InventoryBatch b = new InventoryBatch();
        b.setHospitalId(hospitalId);
        b.setMedicineId(medicineId);
        b.setBatchNumber(batchNumber);
        b.setSupplierName("MedSupply Co");
        b.setManufacturerName("Cipla Ltd");
        b.setManufactureDate(manufactureDate);
        b.setExpiryDate(expiryDate);
        b.setInitialQuantity(Math.max(quantityOnHand, 1));
        b.setQuantityOnHand(quantityOnHand);
        b.setUnitCost(new BigDecimal("12.50"));
        b.setStatus(status);
        b.setReceivedAt(Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(b, "id", id);
        return b;
    }

    public static DailyConsumption consumption(Long hospitalId, Long medicineId, LocalDate date, int qty) {
        DailyConsumption dc = new DailyConsumption();
        dc.setHospitalId(hospitalId);
        dc.setMedicineId(medicineId);
        dc.setConsumptionDate(date);
        dc.setQuantityConsumed(qty);
        dc.setRecordedBy(1L);
        return dc;
    }

    public static HospitalMedicinePolicy policy(Long hospitalId, Long medicineId, int safetyStockQty, int reorderPointQty) {
        HospitalMedicinePolicy p = new HospitalMedicinePolicy();
        p.setHospitalId(hospitalId);
        p.setMedicineId(medicineId);
        p.setSafetyStockQty(safetyStockQty);
        p.setReorderPointQty(reorderPointQty);
        return p;
    }

    public static MediFlowPrincipal principal(Long userId, UserRole role, Long hospitalId) {
        return new MediFlowPrincipal(userId, "user" + userId + "@mediflow.test", "User " + userId, role, hospitalId);
    }
}
