-- MediFlow AI — Phase 5 Schema: Smart Redistribution Recommendations, Transfer Workflow & QR Verification
-- Compatible with MySQL 8 and H2 MODE=MySQL

CREATE TABLE redistribution_recommendations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    donor_hospital_id BIGINT NOT NULL,
    receiver_hospital_id BIGINT NOT NULL,
    medicine_id BIGINT NOT NULL,
    recommended_qty INT NOT NULL,
    donor_usable_stock INT NOT NULL,
    donor_safety_stock INT NOT NULL,
    donor_protected_stock INT NOT NULL,
    donor_surplus INT NOT NULL,
    eligible_batch_qty INT NOT NULL,
    receiver_usable_stock INT NOT NULL,
    destination_target_stock INT NOT NULL,
    destination_deficit INT NOT NULL,
    receiver_days_of_cover DECIMAL(10, 2) NULL,
    distance_km DECIMAL(8, 2) NOT NULL,
    priority_score DECIMAL(5, 2) NOT NULL,
    near_expiry_rescue BOOLEAN NOT NULL DEFAULT FALSE,
    fefo_batch_summary VARCHAR(255) NULL,
    reason_summary VARCHAR(600) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'SUGGESTED',
    generated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at TIMESTAMP(3) NOT NULL,
    CONSTRAINT fk_rec_donor_hospital FOREIGN KEY (donor_hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_rec_receiver_hospital FOREIGN KEY (receiver_hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_rec_medicine FOREIGN KEY (medicine_id) REFERENCES medicines(id) ON DELETE RESTRICT,
    CONSTRAINT chk_rec_distinct_hospitals CHECK (donor_hospital_id <> receiver_hospital_id),
    CONSTRAINT chk_rec_qty_positive CHECK (recommended_qty > 0),
    CONSTRAINT chk_rec_status CHECK (status IN ('SUGGESTED', 'CONVERTED', 'DISMISSED', 'EXPIRED'))
);

CREATE INDEX idx_rec_status_score ON redistribution_recommendations (status, priority_score DESC);
CREATE INDEX idx_rec_receiver_status ON redistribution_recommendations (receiver_hospital_id, status);
CREATE INDEX idx_rec_donor_status ON redistribution_recommendations (donor_hospital_id, status);

CREATE TABLE transfers (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transfer_number VARCHAR(40) NOT NULL,
    recommendation_id BIGINT NULL,
    donor_hospital_id BIGINT NOT NULL,
    receiver_hospital_id BIGINT NOT NULL,
    medicine_id BIGINT NOT NULL,
    requested_qty INT NOT NULL,
    dispatched_qty INT NULL,
    received_qty INT NOT NULL DEFAULT 0,
    status VARCHAR(24) NOT NULL DEFAULT 'REQUESTED',
    priority VARCHAR(16) NOT NULL DEFAULT 'NORMAL',
    reason VARCHAR(255) NULL,
    rejection_reason VARCHAR(255) NULL,
    cancellation_reason VARCHAR(255) NULL,
    receipt_notes VARCHAR(255) NULL,
    idempotency_key VARCHAR(100) NULL,
    dispatch_idempotency_key VARCHAR(100) NULL,
    requested_by BIGINT NOT NULL,
    approved_by BIGINT NULL,
    approved_at TIMESTAMP(3) NULL,
    dispatched_by BIGINT NULL,
    dispatched_at TIMESTAMP(3) NULL,
    received_by BIGINT NULL,
    received_at TIMESTAMP(3) NULL,
    cancelled_by BIGINT NULL,
    cancelled_at TIMESTAMP(3) NULL,
    qr_token VARCHAR(64) NULL,
    qr_signature VARCHAR(128) NULL,
    qr_verified_at TIMESTAMP(3) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_transfers_number UNIQUE (transfer_number),
    CONSTRAINT uk_transfers_recommendation UNIQUE (recommendation_id),
    CONSTRAINT uk_transfers_idempotency UNIQUE (idempotency_key),
    CONSTRAINT uk_transfers_dispatch_idempotency UNIQUE (dispatch_idempotency_key),
    CONSTRAINT uk_transfers_qr_token UNIQUE (qr_token),
    CONSTRAINT fk_transfer_rec FOREIGN KEY (recommendation_id) REFERENCES redistribution_recommendations(id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_donor FOREIGN KEY (donor_hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_receiver FOREIGN KEY (receiver_hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_medicine FOREIGN KEY (medicine_id) REFERENCES medicines(id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_req_user FOREIGN KEY (requested_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_app_user FOREIGN KEY (approved_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_disp_user FOREIGN KEY (dispatched_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_rec_user FOREIGN KEY (received_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_can_user FOREIGN KEY (cancelled_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT chk_transfer_distinct_hospitals CHECK (donor_hospital_id <> receiver_hospital_id),
    CONSTRAINT chk_transfer_requested_pos CHECK (requested_qty > 0),
    CONSTRAINT chk_transfer_received_nonneg CHECK (received_qty >= 0),
    CONSTRAINT chk_transfer_status CHECK (status IN (
        'REQUESTED',
        'APPROVED',
        'REJECTED',
        'DISPATCHED',
        'PARTIALLY_RECEIVED',
        'RECEIVED',
        'CANCELLED'
    )),
    CONSTRAINT chk_transfer_priority CHECK (priority IN ('EMERGENCY', 'HIGH', 'NORMAL'))
);

CREATE INDEX idx_transfers_donor_status ON transfers (donor_hospital_id, status, created_at DESC);
CREATE INDEX idx_transfers_receiver_status ON transfers (receiver_hospital_id, status, created_at DESC);

CREATE TABLE transfer_batch_allocations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transfer_id BIGINT NOT NULL,
    donor_batch_id BIGINT NOT NULL,
    receiver_batch_id BIGINT NULL,
    batch_number VARCHAR(64) NOT NULL,
    supplier_name VARCHAR(160) NOT NULL,
    manufacturer_name VARCHAR(160) NOT NULL,
    manufacture_date DATE NOT NULL,
    expiry_date DATE NOT NULL,
    unit_cost DECIMAL(10, 2) NOT NULL,
    quantity_allocated INT NOT NULL,
    quantity_received INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_tba_transfer FOREIGN KEY (transfer_id) REFERENCES transfers(id) ON DELETE CASCADE,
    CONSTRAINT fk_tba_donor_batch FOREIGN KEY (donor_batch_id) REFERENCES inventory_batches(id) ON DELETE RESTRICT,
    CONSTRAINT fk_tba_receiver_batch FOREIGN KEY (receiver_batch_id) REFERENCES inventory_batches(id) ON DELETE RESTRICT,
    CONSTRAINT chk_tba_alloc_pos CHECK (quantity_allocated > 0),
    CONSTRAINT chk_tba_recv_bounds CHECK (quantity_received >= 0 AND quantity_received <= quantity_allocated)
);

CREATE INDEX idx_tba_transfer ON transfer_batch_allocations (transfer_id);

CREATE TABLE transfer_receipts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transfer_id BIGINT NOT NULL,
    idempotency_key VARCHAR(100) NULL,
    quantity_received INT NOT NULL,
    verified_by_qr BOOLEAN NOT NULL DEFAULT FALSE,
    received_by BIGINT NOT NULL,
    notes VARCHAR(255) NULL,
    received_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_tr_idempotency UNIQUE (idempotency_key),
    CONSTRAINT fk_tr_transfer FOREIGN KEY (transfer_id) REFERENCES transfers(id) ON DELETE CASCADE,
    CONSTRAINT fk_tr_user FOREIGN KEY (received_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT chk_tr_qty_pos CHECK (quantity_received > 0)
);
