-- MediFlow AI — Phase 3 Schema: Daily Consumption & Automated Alerts
-- Compatible with MySQL 8 and H2 MODE=MySQL

CREATE TABLE daily_consumptions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    hospital_id BIGINT NOT NULL,
    medicine_id BIGINT NOT NULL,
    consumption_date DATE NOT NULL,
    quantity_consumed INT NOT NULL,
    ward_or_department VARCHAR(100) NULL,
    notes VARCHAR(255) NULL,
    recorded_by BIGINT NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_consumption_hospital FOREIGN KEY (hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_consumption_medicine FOREIGN KEY (medicine_id) REFERENCES medicines(id) ON DELETE RESTRICT,
    CONSTRAINT fk_consumption_user FOREIGN KEY (recorded_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT chk_consumption_qty_positive CHECK (quantity_consumed > 0)
);

CREATE INDEX idx_consumptions_hosp_med_date ON daily_consumptions (hospital_id, medicine_id, consumption_date);
CREATE INDEX idx_consumptions_hosp_date ON daily_consumptions (hospital_id, consumption_date);

CREATE TABLE alerts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    hospital_id BIGINT NOT NULL,
    medicine_id BIGINT NULL,
    batch_id BIGINT NULL,
    alert_type VARCHAR(40) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    title VARCHAR(160) NOT NULL,
    message VARCHAR(500) NOT NULL,
    is_calculated_estimate BOOLEAN NOT NULL DEFAULT FALSE,
    dedup_key VARCHAR(128) NOT NULL,
    acknowledged_by BIGINT NULL,
    acknowledged_at TIMESTAMP(3) NULL,
    resolved_at TIMESTAMP(3) NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_alert_hospital FOREIGN KEY (hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_alert_medicine FOREIGN KEY (medicine_id) REFERENCES medicines(id) ON DELETE RESTRICT,
    CONSTRAINT fk_alert_batch FOREIGN KEY (batch_id) REFERENCES inventory_batches(id) ON DELETE RESTRICT,
    CONSTRAINT fk_alert_ack_user FOREIGN KEY (acknowledged_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT chk_alert_type CHECK (alert_type IN (
        'LOW_STOCK',
        'STOCKOUT_RISK',
        'EXPIRING_SOON',
        'EXPIRED_BATCH',
        'CRITICAL_INVENTORY'
    )),
    CONSTRAINT chk_alert_severity CHECK (severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW')),
    CONSTRAINT chk_alert_status CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'RESOLVED'))
);

CREATE INDEX idx_alerts_hosp_status ON alerts (hospital_id, status, severity);
CREATE INDEX idx_alerts_dedup_status ON alerts (dedup_key, status);
