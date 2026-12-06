package com.mediflow.redistribution.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "redistribution_recommendations")
public class RedistributionRecommendation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "donor_hospital_id", nullable = false)
    private Long donorHospitalId;

    @Column(name = "receiver_hospital_id", nullable = false)
    private Long receiverHospitalId;

    @Column(name = "medicine_id", nullable = false)
    private Long medicineId;

    @Column(name = "recommended_qty", nullable = false)
    private int recommendedQty;

    @Column(name = "donor_usable_stock", nullable = false)
    private int donorUsableStock;

    @Column(name = "donor_safety_stock", nullable = false)
    private int donorSafetyStock;

    @Column(name = "donor_protected_stock", nullable = false)
    private int donorProtectedStock;

    @Column(name = "donor_surplus", nullable = false)
    private int donorSurplus;

    @Column(name = "eligible_batch_qty", nullable = false)
    private int eligibleBatchQty;

    @Column(name = "receiver_usable_stock", nullable = false)
    private int receiverUsableStock;

    @Column(name = "destination_target_stock", nullable = false)
    private int destinationTargetStock;

    @Column(name = "destination_deficit", nullable = false)
    private int destinationDeficit;

    @Column(name = "receiver_days_of_cover", precision = 10, scale = 2)
    private BigDecimal receiverDaysOfCover;

    @Column(name = "distance_km", nullable = false, precision = 8, scale = 2)
    private BigDecimal distanceKm;

    @Column(name = "priority_score", nullable = false, precision = 5, scale = 2)
    private BigDecimal priorityScore;

    @Column(name = "near_expiry_rescue", nullable = false)
    private boolean nearExpiryRescue;

    @Column(name = "fefo_batch_summary", length = 255)
    private String fefoBatchSummary;

    @Column(name = "reason_summary", nullable = false, length = 600)
    private String reasonSummary;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private RecommendationStatus status = RecommendationStatus.SUGGESTED;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    public RedistributionRecommendation() {}

    public Long getId() { return id; }
    public Long getDonorHospitalId() { return donorHospitalId; }
    public void setDonorHospitalId(Long donorHospitalId) { this.donorHospitalId = donorHospitalId; }
    public Long getReceiverHospitalId() { return receiverHospitalId; }
    public void setReceiverHospitalId(Long receiverHospitalId) { this.receiverHospitalId = receiverHospitalId; }
    public Long getMedicineId() { return medicineId; }
    public void setMedicineId(Long medicineId) { this.medicineId = medicineId; }
    public int getRecommendedQty() { return recommendedQty; }
    public void setRecommendedQty(int recommendedQty) { this.recommendedQty = recommendedQty; }
    public int getDonorUsableStock() { return donorUsableStock; }
    public void setDonorUsableStock(int donorUsableStock) { this.donorUsableStock = donorUsableStock; }
    public int getDonorSafetyStock() { return donorSafetyStock; }
    public void setDonorSafetyStock(int donorSafetyStock) { this.donorSafetyStock = donorSafetyStock; }
    public int getDonorProtectedStock() { return donorProtectedStock; }
    public void setDonorProtectedStock(int donorProtectedStock) { this.donorProtectedStock = donorProtectedStock; }
    public int getDonorSurplus() { return donorSurplus; }
    public void setDonorSurplus(int donorSurplus) { this.donorSurplus = donorSurplus; }
    public int getEligibleBatchQty() { return eligibleBatchQty; }
    public void setEligibleBatchQty(int eligibleBatchQty) { this.eligibleBatchQty = eligibleBatchQty; }
    public int getReceiverUsableStock() { return receiverUsableStock; }
    public void setReceiverUsableStock(int receiverUsableStock) { this.receiverUsableStock = receiverUsableStock; }
    public int getDestinationTargetStock() { return destinationTargetStock; }
    public void setDestinationTargetStock(int destinationTargetStock) { this.destinationTargetStock = destinationTargetStock; }
    public int getDestinationDeficit() { return destinationDeficit; }
    public void setDestinationDeficit(int destinationDeficit) { this.destinationDeficit = destinationDeficit; }
    public BigDecimal getReceiverDaysOfCover() { return receiverDaysOfCover; }
    public void setReceiverDaysOfCover(BigDecimal receiverDaysOfCover) { this.receiverDaysOfCover = receiverDaysOfCover; }
    public BigDecimal getDistanceKm() { return distanceKm; }
    public void setDistanceKm(BigDecimal distanceKm) { this.distanceKm = distanceKm; }
    public BigDecimal getPriorityScore() { return priorityScore; }
    public void setPriorityScore(BigDecimal priorityScore) { this.priorityScore = priorityScore; }
    public boolean isNearExpiryRescue() { return nearExpiryRescue; }
    public void setNearExpiryRescue(boolean nearExpiryRescue) { this.nearExpiryRescue = nearExpiryRescue; }
    public String getFefoBatchSummary() { return fefoBatchSummary; }
    public void setFefoBatchSummary(String fefoBatchSummary) { this.fefoBatchSummary = fefoBatchSummary; }
    public String getReasonSummary() { return reasonSummary; }
    public void setReasonSummary(String reasonSummary) { this.reasonSummary = reasonSummary; }
    public RecommendationStatus getStatus() { return status; }
    public void setStatus(RecommendationStatus status) { this.status = status; }
    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
}
