-- MediFlow AI — Phase 2 Schema: Medicine Catalog, Batch Inventory & Immutable Stock Ledger
-- Compatible with MySQL 8 and H2 MODE=MySQL

CREATE TABLE medicines (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    medicine_code VARCHAR(40) NOT NULL,
    generic_name VARCHAR(160) NOT NULL,
    brand_name VARCHAR(160) NOT NULL,
    dosage_form VARCHAR(64) NOT NULL,
    strength VARCHAR(64) NOT NULL,
    unit_of_measure VARCHAR(32) NOT NULL,
    category VARCHAR(80) NOT NULL,
    storage_type VARCHAR(32) NOT NULL DEFAULT 'AMBIENT',
    default_safety_stock_qty INT NOT NULL DEFAULT 50,
    min_shelf_life_days INT NOT NULL DEFAULT 15,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_medicines_code UNIQUE (medicine_code),
    CONSTRAINT uk_medicines_canonical_identity UNIQUE (generic_name, dosage_form, strength, unit_of_measure),
    CONSTRAINT chk_medicines_storage_type CHECK (storage_type IN ('AMBIENT', 'COLD_CHAIN', 'CONTROLLED')),
    CONSTRAINT chk_medicines_safety_stock CHECK (default_safety_stock_qty >= 0),
    CONSTRAINT chk_medicines_shelf_life CHECK (min_shelf_life_days >= 0)
);

CREATE INDEX idx_medicines_generic_brand ON medicines (generic_name, brand_name);
CREATE INDEX idx_medicines_category_active ON medicines (category, is_active);

CREATE TABLE hospital_medicine_policies (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    hospital_id BIGINT NOT NULL,
    medicine_id BIGINT NOT NULL,
    safety_stock_qty INT NOT NULL,
    reorder_point_qty INT NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_policy_hosp_med UNIQUE (hospital_id, medicine_id),
    CONSTRAINT fk_policy_hospital FOREIGN KEY (hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_policy_medicine FOREIGN KEY (medicine_id) REFERENCES medicines(id) ON DELETE RESTRICT,
    CONSTRAINT chk_policy_safety CHECK (safety_stock_qty >= 0),
    CONSTRAINT chk_policy_reorder CHECK (reorder_point_qty >= 0)
);

CREATE TABLE inventory_batches (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    hospital_id BIGINT NOT NULL,
    medicine_id BIGINT NOT NULL,
    batch_number VARCHAR(64) NOT NULL,
    supplier_name VARCHAR(160) NOT NULL,
    manufacturer_name VARCHAR(160) NOT NULL,
    manufacture_date DATE NOT NULL,
    expiry_date DATE NOT NULL,
    initial_quantity INT NOT NULL,
    quantity_on_hand INT NOT NULL,
    unit_cost DECIMAL(10, 2) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    version BIGINT NOT NULL DEFAULT 0,
    received_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_batch_hosp_med_num UNIQUE (hospital_id, medicine_id, batch_number),
    CONSTRAINT fk_batch_hospital FOREIGN KEY (hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_batch_medicine FOREIGN KEY (medicine_id) REFERENCES medicines(id) ON DELETE RESTRICT,
    CONSTRAINT chk_batch_dates CHECK (expiry_date > manufacture_date),
    CONSTRAINT chk_batch_initial_qty CHECK (initial_quantity >= 0),
    CONSTRAINT chk_batch_qty_non_negative CHECK (quantity_on_hand >= 0),
    CONSTRAINT chk_batch_unit_cost CHECK (unit_cost >= 0),
    CONSTRAINT chk_batch_status CHECK (status IN ('ACTIVE', 'DEPLETED', 'EXPIRED', 'QUARANTINED'))
);

CREATE INDEX idx_batches_fefo ON inventory_batches (hospital_id, medicine_id, status, expiry_date);
CREATE INDEX idx_batches_expiry ON inventory_batches (hospital_id, expiry_date, status);

CREATE TABLE stock_movements (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    hospital_id BIGINT NOT NULL,
    medicine_id BIGINT NOT NULL,
    batch_id BIGINT NOT NULL,
    movement_type VARCHAR(32) NOT NULL,
    quantity_delta INT NOT NULL,
    balance_after INT NOT NULL,
    reference_type VARCHAR(32) NOT NULL,
    reference_id BIGINT NULL,
    reference_code VARCHAR(80) NULL,
    performed_by BIGINT NOT NULL,
    notes VARCHAR(255) NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_movement_hospital FOREIGN KEY (hospital_id) REFERENCES hospitals(id) ON DELETE RESTRICT,
    CONSTRAINT fk_movement_medicine FOREIGN KEY (medicine_id) REFERENCES medicines(id) ON DELETE RESTRICT,
    CONSTRAINT fk_movement_batch FOREIGN KEY (batch_id) REFERENCES inventory_batches(id) ON DELETE RESTRICT,
    CONSTRAINT fk_movement_user FOREIGN KEY (performed_by) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT chk_movement_type CHECK (movement_type IN (
        'OPENING_STOCK',
        'PURCHASE_RECEIPT',
        'CONSUMPTION',
        'ADJUSTMENT',
        'EXPIRED_WRITE_OFF',
        'TRANSFER_DISPATCH_OUT',
        'TRANSFER_RECEIPT_IN'
    )),
    CONSTRAINT chk_movement_delta_nonzero CHECK (quantity_delta <> 0),
    CONSTRAINT chk_movement_balance_non_negative CHECK (balance_after >= 0)
);

CREATE INDEX idx_movements_hosp_created ON stock_movements (hospital_id, created_at);
CREATE INDEX idx_movements_hosp_med_created ON stock_movements (hospital_id, medicine_id, created_at);
CREATE INDEX idx_movements_batch ON stock_movements (batch_id, created_at);
