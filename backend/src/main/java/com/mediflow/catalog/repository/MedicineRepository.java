package com.mediflow.catalog.repository;

import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MedicineRepository extends JpaRepository<Medicine, Long> {

    boolean existsByMedicineCodeIgnoreCase(String medicineCode);

    Optional<Medicine> findByMedicineCodeIgnoreCase(String medicineCode);

    @Query("""
            SELECT CASE WHEN COUNT(m) > 0 THEN true ELSE false END
            FROM Medicine m
            WHERE LOWER(m.genericName) = LOWER(:genericName)
              AND LOWER(m.dosageForm) = LOWER(:dosageForm)
              AND LOWER(m.strength) = LOWER(:strength)
              AND LOWER(m.unitOfMeasure) = LOWER(:unitOfMeasure)
              AND (:excludeId IS NULL OR m.id <> :excludeId)
            """)
    boolean existsCanonicalIdentity(
            @Param("genericName") String genericName,
            @Param("dosageForm") String dosageForm,
            @Param("strength") String strength,
            @Param("unitOfMeasure") String unitOfMeasure,
            @Param("excludeId") Long excludeId
    );

    @Query("""
            SELECT m FROM Medicine m
            WHERE (:activeOnly = false OR m.active = true)
              AND (:storageType IS NULL OR m.storageType = :storageType)
              AND (:category IS NULL OR LOWER(m.category) = LOWER(:category))
              AND (:q IS NULL OR :q = ''
                   OR LOWER(m.genericName) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(m.brandName) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(m.medicineCode) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(m.category) LIKE LOWER(CONCAT('%', :q, '%')))
            ORDER BY m.genericName ASC, m.strength ASC
            """)
    List<Medicine> searchCatalog(
            @Param("q") String q,
            @Param("storageType") StorageType storageType,
            @Param("category") String category,
            @Param("activeOnly") boolean activeOnly
    );
}
