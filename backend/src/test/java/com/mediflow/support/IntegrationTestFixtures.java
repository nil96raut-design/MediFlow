package com.mediflow.support;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.catalog.domain.HospitalMedicinePolicy;
import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.repository.HospitalMedicinePolicyRepository;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.security.JwtService;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.consumption.domain.DailyConsumption;
import com.mediflow.consumption.repository.DailyConsumptionRepository;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import com.mediflow.inventory.domain.BatchStatus;
import com.mediflow.inventory.domain.InventoryBatch;
import com.mediflow.inventory.repository.InventoryBatchRepository;
import com.mediflow.ledger.domain.MovementType;
import com.mediflow.ledger.domain.StockMovement;
import com.mediflow.ledger.repository.StockMovementRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Deterministic persistence helpers for MySQL integration and critical acceptance tests.
 */
@Component
public class IntegrationTestFixtures {

    private final HospitalRepository hospitalRepository;
    private final UserRepository userRepository;
    private final MedicineRepository medicineRepository;
    private final HospitalMedicinePolicyRepository policyRepository;
    private final InventoryBatchRepository batchRepository;
    private final StockMovementRepository movementRepository;
    private final DailyConsumptionRepository consumptionRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public IntegrationTestFixtures(
            HospitalRepository hospitalRepository,
            UserRepository userRepository,
            MedicineRepository medicineRepository,
            HospitalMedicinePolicyRepository policyRepository,
            InventoryBatchRepository batchRepository,
            StockMovementRepository movementRepository,
            DailyConsumptionRepository consumptionRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService
    ) {
        this.hospitalRepository = hospitalRepository;
        this.userRepository = userRepository;
        this.medicineRepository = medicineRepository;
        this.policyRepository = policyRepository;
        this.batchRepository = batchRepository;
        this.movementRepository = movementRepository;
        this.consumptionRepository = consumptionRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public Hospital createHospital(String code, String name, double lat, double lon) {
        Hospital h = new Hospital();
        h.setHospitalCode(code);
        h.setName(name);
        h.setCity("Mumbai");
        h.setState("Maharashtra");
        h.setLatitude(BigDecimal.valueOf(lat));
        h.setLongitude(BigDecimal.valueOf(lon));
        h.setActive(true);
        return hospitalRepository.save(h);
    }

    public User createUser(Long hospitalId, String email, UserRole role) {
        User u = new User();
        u.setHospitalId(hospitalId);
        u.setEmail(email);
        u.setFullName(role.name() + " User");
        u.setPasswordHash(passwordEncoder.encode("StrongTestPass#2026"));
        u.setRole(role);
        u.setActive(true);
        return userRepository.save(u);
    }

    public String tokenFor(User user) {
        return jwtService.generateToken(user);
    }

    public Medicine createMedicine(
            String code,
            String genericName,
            String dosageForm,
            String strength,
            int defaultSafetyStock,
            int minShelfLifeDays
    ) {
        Medicine m = new Medicine();
        m.setMedicineCode(code);
        m.setGenericName(genericName);
        m.setBrandName(genericName + "Brand");
        m.setDosageForm(dosageForm);
        m.setStrength(strength);
        m.setUnitOfMeasure("UNITS");
        m.setCategory("Essential");
        m.setStorageType(StorageType.AMBIENT);
        m.setDefaultSafetyStockQty(defaultSafetyStock);
        m.setMinShelfLifeDays(minShelfLifeDays);
        m.setActive(true);
        return medicineRepository.save(m);
    }

    public HospitalMedicinePolicy createPolicy(Long hospitalId, Long medicineId, int safetyStock, int reorderPoint) {
        HospitalMedicinePolicy p = new HospitalMedicinePolicy();
        p.setHospitalId(hospitalId);
        p.setMedicineId(medicineId);
        p.setSafetyStockQty(safetyStock);
        p.setReorderPointQty(reorderPoint);
        return policyRepository.save(p);
    }

    public InventoryBatch seedOpeningBatch(
            Long hospitalId,
            Long medicineId,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            int quantity,
            Long actorUserId
    ) {
        InventoryBatch b = new InventoryBatch();
        b.setHospitalId(hospitalId);
        b.setMedicineId(medicineId);
        b.setBatchNumber(batchNumber);
        b.setSupplierName("Test Supplier");
        b.setManufacturerName("Test Pharma");
        b.setManufactureDate(manufactureDate);
        b.setExpiryDate(expiryDate);
        b.setInitialQuantity(quantity);
        b.setQuantityOnHand(quantity);
        b.setUnitCost(new BigDecimal("18.50"));
        b.setStatus(BatchStatus.ACTIVE);
        b.setReceivedAt(Instant.now());
        InventoryBatch saved = batchRepository.save(b);

        if (quantity > 0) {
            StockMovement sm = new StockMovement();
            sm.setHospitalId(hospitalId);
            sm.setMedicineId(medicineId);
            sm.setBatchId(saved.getId());
            sm.setMovementType(MovementType.OPENING_STOCK);
            sm.setQuantityDelta(quantity);
            sm.setBalanceAfter(quantity);
            sm.setReferenceType("OPENING_STOCK");
            sm.setReferenceId(saved.getId());
            sm.setReferenceCode(batchNumber);
            sm.setPerformedBy(actorUserId);
            sm.setNotes("Seeded batch");
            sm.setCreatedAt(Instant.now());
            movementRepository.save(sm);
        }
        return saved;
    }

    public DailyConsumption recordConsumptionHistory(
            Long hospitalId,
            Long medicineId,
            LocalDate date,
            int qty,
            Long recordedBy
    ) {
        DailyConsumption dc = new DailyConsumption();
        dc.setHospitalId(hospitalId);
        dc.setMedicineId(medicineId);
        dc.setConsumptionDate(date);
        dc.setQuantityConsumed(qty);
        dc.setRecordedBy(recordedBy);
        return consumptionRepository.save(dc);
    }

    public void authenticate(User user) {
        MediFlowPrincipal p = new MediFlowPrincipal(
                user.getId(), user.getEmail(), user.getFullName(), user.getRole(), user.getHospitalId()
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.authorities())
        );
    }

    public void clearAuth() {
        SecurityContextHolder.clearContext();
    }
}
