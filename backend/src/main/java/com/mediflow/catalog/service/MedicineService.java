package com.mediflow.catalog.service;

import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import com.mediflow.catalog.dto.MedicineDtos;
import com.mediflow.catalog.repository.MedicineRepository;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class MedicineService {

    private final MedicineRepository medicineRepository;

    public MedicineService(MedicineRepository medicineRepository) {
        this.medicineRepository = medicineRepository;
    }

    @Transactional(readOnly = true)
    public List<MedicineDtos.MedicineResponse> search(
            String query,
            StorageType storageType,
            String category,
            boolean activeOnly
    ) {
        String normalizedQuery = query != null ? query.trim() : null;
        String normalizedCategory = (category != null && !category.isBlank()) ? category.trim() : null;
        return medicineRepository.searchCatalog(normalizedQuery, storageType, normalizedCategory, activeOnly)
                .stream()
                .map(MedicineDtos.MedicineResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public MedicineDtos.MedicineResponse getById(Long id) {
        return MedicineDtos.MedicineResponse.from(findEntityOrThrow(id));
    }

    @Transactional
    public MedicineDtos.MedicineResponse create(MedicineDtos.CreateMedicineRequest request) {
        String code = request.medicineCode().trim().toUpperCase();
        if (medicineRepository.existsByMedicineCodeIgnoreCase(code)) {
            throw new DomainException(ErrorCode.DUPLICATE_RESOURCE, "Medicine code already exists: " + code);
        }

        String generic = request.genericName().trim();
        String form = request.dosageForm().trim().toUpperCase();
        String strength = request.strength().trim();
        String unit = request.unitOfMeasure().trim().toUpperCase();

        assertUniqueCanonicalIdentity(generic, form, strength, unit, null);

        Medicine medicine = new Medicine();
        medicine.setMedicineCode(code);
        medicine.setGenericName(generic);
        medicine.setBrandName(request.brandName().trim());
        medicine.setDosageForm(form);
        medicine.setStrength(strength);
        medicine.setUnitOfMeasure(unit);
        medicine.setCategory(request.category().trim());
        medicine.setStorageType(request.storageType());
        medicine.setDefaultSafetyStockQty(request.defaultSafetyStockQty());
        medicine.setMinShelfLifeDays(request.minShelfLifeDays());
        medicine.setActive(true);

        return MedicineDtos.MedicineResponse.from(medicineRepository.save(medicine));
    }

    @Transactional
    public MedicineDtos.MedicineResponse update(Long id, MedicineDtos.UpdateMedicineRequest request) {
        Medicine medicine = findEntityOrThrow(id);

        String generic = request.genericName().trim();
        String form = request.dosageForm().trim().toUpperCase();
        String strength = request.strength().trim();
        String unit = request.unitOfMeasure().trim().toUpperCase();

        assertUniqueCanonicalIdentity(generic, form, strength, unit, id);

        medicine.setGenericName(generic);
        medicine.setBrandName(request.brandName().trim());
        medicine.setDosageForm(form);
        medicine.setStrength(strength);
        medicine.setUnitOfMeasure(unit);
        medicine.setCategory(request.category().trim());
        medicine.setStorageType(request.storageType());
        medicine.setDefaultSafetyStockQty(request.defaultSafetyStockQty());
        medicine.setMinShelfLifeDays(request.minShelfLifeDays());
        if (request.active() != null) {
            medicine.setActive(request.active());
        }

        return MedicineDtos.MedicineResponse.from(medicineRepository.save(medicine));
    }

    @Transactional
    public MedicineDtos.MedicineResponse deactivate(Long id) {
        Medicine medicine = findEntityOrThrow(id);
        medicine.setActive(false);
        return MedicineDtos.MedicineResponse.from(medicineRepository.save(medicine));
    }

    @Transactional(readOnly = true)
    public Medicine findEntityOrThrow(Long id) {
        return medicineRepository.findById(id)
                .orElseThrow(() -> new DomainException(ErrorCode.RESOURCE_NOT_FOUND, "Medicine not found: " + id));
    }

    private void assertUniqueCanonicalIdentity(
            String genericName,
            String dosageForm,
            String strength,
            String unitOfMeasure,
            Long excludeId
    ) {
        if (medicineRepository.existsCanonicalIdentity(genericName, dosageForm, strength, unitOfMeasure, excludeId)) {
            throw new DomainException(
                    ErrorCode.DUPLICATE_RESOURCE,
                    "A medicine with the same canonical identity (generic name, dosage form, strength, unit) already exists."
            );
        }
    }
}
