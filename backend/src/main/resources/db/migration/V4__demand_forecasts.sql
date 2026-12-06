-- MediFlow AI — Phase 4 Schema: Demand Forecasting Engine (WMA_7_28_V1)
-- Compatible with MySQL 8 and H2 MODE=MySQL

CREATE TABLE demand_forecasts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    hospital_id BIGINT NOT NULL,
    medicine_id BIGINT NOT NULL,
    forecast_date DATE NOT NULL,
    avg_last_7d DECIMAL(10, 2) NOT NULL,
    avg_last_28d DECIMAL(10, 2) NOT NULL,
    avg_daily_demand DECIMAL(10, 2) NOT NULL,
    predicted_7d_demand DECIMAL(10, 2) NOT NULL,
    predicted_14d_demand DECIMAL(10, 2) NOT NULL,
    current_usable_stock INT NOT NULL,
    safety_stock_qty INT NOT NULL,
    reorder_point_qty INT NOT NULL,
    predicted_shortage_qty INT NOT NULL DEFAULT 0,
    days_of_cover DECIMAL(10, 2) NULL,
    confidence_level VARCHAR(20) NOT NULL,
    history_days_count INT NOT NULL DEFAULT 0,
    confidence_reason VARCHAR(255) NULL,
    model_version VARCHAR(32) NOT NULL DEFAULT 'WMA_7_28_V1',
    calculated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_forecast_hosp_med_date UNIQUE (hospital_id, medicine_id, forecast_date),
    CONSTRAINT fk_forecast_hospital FOREIGN KEY (hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_forecast_medicine FOREIGN KEY (medicine_id) REFERENCES medicines(id) ON DELETE RESTRICT,
    CONSTRAINT chk_forecast_avg7 CHECK (avg_last_7d >= 0),
    CONSTRAINT chk_forecast_avg28 CHECK (avg_last_28d >= 0),
    CONSTRAINT chk_forecast_daily CHECK (avg_daily_demand >= 0),
    CONSTRAINT chk_forecast_7d CHECK (predicted_7d_demand >= 0),
    CONSTRAINT chk_forecast_14d CHECK (predicted_14d_demand >= 0),
    CONSTRAINT chk_forecast_stock CHECK (current_usable_stock >= 0),
    CONSTRAINT chk_forecast_safety CHECK (safety_stock_qty >= 0),
    CONSTRAINT chk_forecast_reorder CHECK (reorder_point_qty >= 0),
    CONSTRAINT chk_forecast_shortage CHECK (predicted_shortage_qty >= 0),
    CONSTRAINT chk_forecast_confidence CHECK (confidence_level IN ('HIGH', 'MEDIUM', 'LOW', 'UNAVAILABLE'))
);

CREATE INDEX idx_forecasts_hosp_date ON demand_forecasts (hospital_id, forecast_date);
CREATE INDEX idx_forecasts_hosp_med_date ON demand_forecasts (hospital_id, medicine_id, forecast_date);
