package com.mediflow.catalog.repository;

import com.mediflow.catalog.domain.HospitalMedicinePolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface HospitalMedicinePolicyRepository extends JpaRepository<HospitalMedicinePolicy, Long> {

    Optional<HospitalMedicinePolicy> findByHospitalIdAndMedicineId(Long hospitalId, Long medicineId);
}
