package com.mediflow.forecasting.domain;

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
import java.time.LocalDate;

@Entity
@Table(name = "demand_forecasts")
public class DemandForecast {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "hospital_id", nullable = false)
    private Long hospitalId;

    @Column(name = "medicine_id", nullable = false)
    private Long medicineId;

    @Column(name = "forecast_date", nullable = false)
    private LocalDate forecastDate;

    @Column(name = "avg_last_7d", nullable = false, precision = 10, scale = 2)
    private BigDecimal avgLast7d;

    @Column(name = "avg_last_28d", nullable = false, precision = 10, scale = 2)
    private BigDecimal avgLast28d;

    @Column(name = "avg_daily_demand", nullable = false, precision = 10, scale = 2)
    private BigDecimal avgDailyDemand;

    @Column(name = "predicted_7d_demand", nullable = false, precision = 10, scale = 2)
    private BigDecimal predicted7dDemand;

    @Column(name = "predicted_14d_demand", nullable = false, precision = 10, scale = 2)
    private BigDecimal predicted14dDemand;

    @Column(name = "current_usable_stock", nullable = false)
    private int currentUsableStock;

    @Column(name = "safety_stock_qty", nullable = false)
    private int safetyStockQty;

    @Column(name = "reorder_point_qty", nullable = false)
    private int reorderPointQty;

    @Column(name = "predicted_shortage_qty", nullable = false)
    private int predictedShortageQty;

    @Column(name = "days_of_cover", precision = 10, scale = 2)
    private BigDecimal daysOfCover;

    @Enumerated(EnumType.STRING)
    @Column(name = "confidence_level", nullable = false, length = 20)
    private ForecastConfidence confidenceLevel;

    @Column(name = "history_days_count", nullable = false)
    private int historyDaysCount;

    @Column(name = "confidence_reason", length = 255)
    private String confidenceReason;

    @Column(name = "model_version", nullable = false, length = 32)
    private String modelVersion;

    @Column(name = "calculated_at", nullable = false)
    private Instant calculatedAt;

    public DemandForecast() {}

    public Long getId() { return id; }
    public Long getHospitalId() { return hospitalId; }
    public void setHospitalId(Long hospitalId) { this.hospitalId = hospitalId; }
    public Long getMedicineId() { return medicineId; }
    public void setMedicineId(Long medicineId) { this.medicineId = medicineId; }
    public LocalDate getForecastDate() { return forecastDate; }
    public void setForecastDate(LocalDate forecastDate) { this.forecastDate = forecastDate; }
    public BigDecimal getAvgLast7d() { return avgLast7d; }
    public void setAvgLast7d(BigDecimal avgLast7d) { this.avgLast7d = avgLast7d; }
    public BigDecimal getAvgLast28d() { return avgLast28d; }
    public void setAvgLast28d(BigDecimal avgLast28d) { this.avgLast28d = avgLast28d; }
    public BigDecimal getAvgDailyDemand() { return avgDailyDemand; }
    public void setAvgDailyDemand(BigDecimal avgDailyDemand) { this.avgDailyDemand = avgDailyDemand; }
    public BigDecimal getPredicted7dDemand() { return predicted7dDemand; }
    public void setPredicted7dDemand(BigDecimal predicted7dDemand) { this.predicted7dDemand = predicted7dDemand; }
    public BigDecimal getPredicted14dDemand() { return predicted14dDemand; }
    public void setPredicted14dDemand(BigDecimal predicted14dDemand) { this.predicted14dDemand = predicted14dDemand; }
    public int getCurrentUsableStock() { return currentUsableStock; }
    public void setCurrentUsableStock(int currentUsableStock) { this.currentUsableStock = currentUsableStock; }
    public int getSafetyStockQty() { return safetyStockQty; }
    public void setSafetyStockQty(int safetyStockQty) { this.safetyStockQty = safetyStockQty; }
    public int getReorderPointQty() { return reorderPointQty; }
    public void setReorderPointQty(int reorderPointQty) { this.reorderPointQty = reorderPointQty; }
    public int getPredictedShortageQty() { return predictedShortageQty; }
    public void setPredictedShortageQty(int predictedShortageQty) { this.predictedShortageQty = predictedShortageQty; }
    public BigDecimal getDaysOfCover() { return daysOfCover; }
    public void setDaysOfCover(BigDecimal daysOfCover) { this.daysOfCover = daysOfCover; }
    public ForecastConfidence getConfidenceLevel() { return confidenceLevel; }
    public void setConfidenceLevel(ForecastConfidence confidenceLevel) { this.confidenceLevel = confidenceLevel; }
    public int getHistoryDaysCount() { return historyDaysCount; }
    public void setHistoryDaysCount(int historyDaysCount) { this.historyDaysCount = historyDaysCount; }
    public String getConfidenceReason() { return confidenceReason; }
    public void setConfidenceReason(String confidenceReason) { this.confidenceReason = confidenceReason; }
    public String getModelVersion() { return modelVersion; }
    public void setModelVersion(String modelVersion) { this.modelVersion = modelVersion; }
    public Instant getCalculatedAt() { return calculatedAt; }
    public void setCalculatedAt(Instant calculatedAt) { this.calculatedAt = calculatedAt; }
}
