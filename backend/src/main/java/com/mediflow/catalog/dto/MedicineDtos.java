package com.mediflow.catalog.dto;

import com.mediflow.catalog.domain.Medicine;
import com.mediflow.catalog.domain.StorageType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class MedicineDtos {

    private MedicineDtos() {}

    public record CreateMedicineRequest(
            @NotBlank(message = "Medicine code is required")
            @Size(max = 40)
            String medicineCode,

            @NotBlank(message = "Generic name is required")
            @Size(max = 160)
            String genericName,

            @NotBlank(message = "Brand name is required")
            @Size(max = 160)
            String brandName,

            @NotBlank(message = "Dosage form is required")
            @Size(max = 64)
            String dosageForm,

            @NotBlank(message = "Strength is required")
            @Size(max = 64)
            String strength,

            @NotBlank(message = "Unit of measure is required")
            @Size(max = 32)
            String unitOfMeasure,

            @NotBlank(message = "Category is required")
            @Size(max = 80)
            String category,

            @NotNull(message = "Storage type is required")
            StorageType storageType,

            @Min(value = 0, message = "Default safety stock cannot be negative")
            int defaultSafetyStockQty,

            @Min(value = 0, message = "Minimum shelf life cannot be negative")
            int minShelfLifeDays
    ) {}

    public record UpdateMedicineRequest(
            @NotBlank(message = "Generic name is required")
            @Size(max = 160)
            String genericName,

            @NotBlank(message = "Brand name is required")
            @Size(max = 160)
            String brandName,

            @NotBlank(message = "Dosage form is required")
            @Size(max = 64)
            String dosageForm,

            @NotBlank(message = "Strength is required")
            @Size(max = 64)
            String strength,

            @NotBlank(message = "Unit of measure is required")
            @Size(max = 32)
            String unitOfMeasure,

            @NotBlank(message = "Category is required")
            @Size(max = 80)
            String category,

            @NotNull(message = "Storage type is required")
            StorageType storageType,

            @Min(value = 0, message = "Default safety stock cannot be negative")
            int defaultSafetyStockQty,

            @Min(value = 0, message = "Minimum shelf life cannot be negative")
            int minShelfLifeDays,

            Boolean active
    ) {}

    public record MedicineResponse(
            Long id,
            String medicineCode,
            String genericName,
            String brandName,
            String dosageForm,
            String strength,
            String unitOfMeasure,
            String category,
            StorageType storageType,
            int defaultSafetyStockQty,
            int minShelfLifeDays,
            boolean active,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static MedicineResponse from(Medicine m) {
            return new MedicineResponse(
                    m.getId(),
                    m.getMedicineCode(),
                    m.getGenericName(),
                    m.getBrandName(),
                    m.getDosageForm(),
                    m.getStrength(),
                    m.getUnitOfMeasure(),
                    m.getCategory(),
                    m.getStorageType(),
                    m.getDefaultSafetyStockQty(),
                    m.getMinShelfLifeDays(),
                    m.isActive(),
                    m.getCreatedAt(),
                    m.getUpdatedAt()
            );
        }
    }
}
