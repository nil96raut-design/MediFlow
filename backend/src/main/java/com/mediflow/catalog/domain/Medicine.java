package com.mediflow.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "medicines")
public class Medicine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "medicine_code", nullable = false, unique = true, length = 40)
    private String medicineCode;

    @Column(name = "generic_name", nullable = false, length = 160)
    private String genericName;

    @Column(name = "brand_name", nullable = false, length = 160)
    private String brandName;

    @Column(name = "dosage_form", nullable = false, length = 64)
    private String dosageForm;

    @Column(nullable = false, length = 64)
    private String strength;

    @Column(name = "unit_of_measure", nullable = false, length = 32)
    private String unitOfMeasure;

    @Column(nullable = false, length = 80)
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(name = "storage_type", nullable = false, length = 32)
    private StorageType storageType = StorageType.AMBIENT;

    @Column(name = "default_safety_stock_qty", nullable = false)
    private int defaultSafetyStockQty = 50;

    @Column(name = "min_shelf_life_days", nullable = false)
    private int minShelfLifeDays = 15;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Medicine() {}

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getMedicineCode() { return medicineCode; }
    public void setMedicineCode(String medicineCode) { this.medicineCode = medicineCode; }
    public String getGenericName() { return genericName; }
    public void setGenericName(String genericName) { this.genericName = genericName; }
    public String getBrandName() { return brandName; }
    public void setBrandName(String brandName) { this.brandName = brandName; }
    public String getDosageForm() { return dosageForm; }
    public void setDosageForm(String dosageForm) { this.dosageForm = dosageForm; }
    public String getStrength() { return strength; }
    public void setStrength(String strength) { this.strength = strength; }
    public String getUnitOfMeasure() { return unitOfMeasure; }
    public void setUnitOfMeasure(String unitOfMeasure) { this.unitOfMeasure = unitOfMeasure; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public StorageType getStorageType() { return storageType; }
    public void setStorageType(StorageType storageType) { this.storageType = storageType; }
    public int getDefaultSafetyStockQty() { return defaultSafetyStockQty; }
    public void setDefaultSafetyStockQty(int defaultSafetyStockQty) { this.defaultSafetyStockQty = defaultSafetyStockQty; }
    public int getMinShelfLifeDays() { return minShelfLifeDays; }
    public void setMinShelfLifeDays(int minShelfLifeDays) { this.minShelfLifeDays = minShelfLifeDays; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
