# MediFlow AI — Database Schema Specification

> **Database Engine**: MySQL 8.x (InnoDB, `utf8mb4_unicode_ci`)  
> **Schema Management**: Flyway (`backend/src/main/resources/db/migration/`) with `spring.jpa.hibernate.ddl-auto=validate`  
> **Companion Docs**: [ARCHITECTURE.md](./ARCHITECTURE.md) | [API_CONTRACT.md](./API_CONTRACT.md) | [PRODUCT_REQUIREMENTS.md](./PRODUCT_REQUIREMENTS.md)

---

## 1. Schema Design Principles

1. **Primary Keys**: `BIGINT AUTO_INCREMENT` for optimal InnoDB clustered index performance, paired with unique business identifiers (`hospital_code`, `medicine_code`, `transfer_number`, `qr_token`).
2. **Timestamps**: `TIMESTAMP(3)` stored in UTC (`DEFAULT CURRENT_TIMESTAMP(3)`). Expiry dates and consumption dates use `DATE`.
3. **Database-Enforced Invariants**:
   - MySQL 8 `CHECK (quantity_on_hand >= 0)` guarantees non-negative inventory at the storage engine level.
   - `UNIQUE KEY uk_medicine_identity (generic_name, dosage_form, strength, unit_of_measure)` prevents duplicate/ambiguous catalog entries and enforces **exact medicine identity matching**.
   - `UNIQUE` constraints on `transfers.idempotency_key`, `transfers.qr_token`, and `transfers.recommendation_id` prevent duplicate transfer creation and duplicate receipt processing.
4. **Immutability**: `stock_movements` is append-only (no `UPDATE` or `DELETE` paths in repositories or services).

---

## 2. Entity Relationship Diagram

```mermaid
erDiagram
    hospitals ||--o{ users : employs
    hospitals ||--o{ hospital_medicine_policies : configures
    hospitals ||--o{ inventory_batches : holds
    hospitals ||--o{ stock_movements : records
    hospitals ||--o{ daily_consumptions : logs
    hospitals ||--o{ demand_forecasts : computes
    hospitals ||--o{ alerts : receives
    hospitals ||--o{ redistribution_recommendations : participates_in
    hospitals ||--o{ transfers : participates_in

    medicines ||--o{ hospital_medicine_policies : governed_by
    medicines ||--o{ inventory_batches : stocked_in
    medicines ||--o{ stock_movements : tracked_in
    medicines ||--o{ daily_consumptions : consumed_as
    medicines ||--o{ demand_forecasts : forecasted_for
    medicines ||--o{ redistribution_recommendations : matched_by
    medicines ||--o{ transfers : transferred_as

    inventory_batches ||--o{ stock_movements : changes
    inventory_batches ||--o{ transfer_batch_allocations : allocates
    redistribution_recommendations ||--o| transfers : converts_to
    transfers ||--o{ transfer_batch_allocations : ships
    transfers ||--o{ transfer_receipts : records_receipt
```

---

## 3. Canonical Enumerations (Stored as Constrained `VARCHAR`)

| Field | Allowed Values |
| :--- | :--- |
| `users.role` | `NETWORK_ADMIN`, `HOSPITAL_ADMIN`, `PHARMACIST`, `ANALYST` |
| `medicines.storage_type` | `AMBIENT`, `COLD_CHAIN`, `CONTROLLED` |
| `inventory_batches.status` | `ACTIVE`, `DEPLETED`, `EXPIRED`, `QUARANTINED` |
| `stock_movements.movement_type` | `OPENING_STOCK`, `PURCHASE_RECEIPT`, `CONSUMPTION`, `ADJUSTMENT`, `TRANSFER_DISPATCH_OUT`, `TRANSFER_RECEIPT_IN`, `EXPIRED_WRITE_OFF` |
| `alerts.alert_type` | `LOW_STOCK`, `STOCKOUT_RISK`, `EXPIRING_SOON`, `EXPIRED_BATCH`, `CRITICAL_INVENTORY` *(Phase 3)*; `TRANSFER_APPROVAL_NEEDED`, `TRANSFER_DISPATCHED` *(planned)* |
| `alerts.severity` | `CRITICAL`, `HIGH`, `MEDIUM`, `LOW` |
| `alerts.status` | `OPEN`, `ACKNOWLEDGED`, `RESOLVED` |
| `redistribution_recommendations.status` | `SUGGESTED`, `CONVERTED`, `DISMISSED`, `EXPIRED` |
| `transfers.status` | `REQUESTED`, `APPROVED`, `REJECTED`, `DISPATCHED`, `PARTIALLY_RECEIVED`, `RECEIVED`, `CANCELLED` |
| `transfers.priority` | `EMERGENCY`, `HIGH`, `NORMAL` |

---

## 4. Table Definitions

### 4.1 Hospitals, Users & Catalog

#### `hospitals`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `hospital_code` | `VARCHAR(32)` | `NOT NULL, UNIQUE` (e.g., `HOSP-DEL-01`) |
| `name` | `VARCHAR(160)` | `NOT NULL` |
| `city` | `VARCHAR(100)` | `NOT NULL` |
| `state` | `VARCHAR(100)` | `NOT NULL` |
| `address` | `VARCHAR(255)` | `NULL` |
| `latitude` | `DECIMAL(9,6)` | `NOT NULL` (for Haversine distance scoring) |
| `longitude` | `DECIMAL(9,6)` | `NOT NULL` |
| `contact_phone` | `VARCHAR(32)` | `NULL` |
| `contact_email` | `VARCHAR(160)` | `NULL` |
| `is_active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` |
| `created_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |
| `updated_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)` |

#### `users`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `hospital_id` | `BIGINT` | `NULL` strictly for `NETWORK_ADMIN`; `FK -> hospitals(id)` |
| `email` | `VARCHAR(160)` | `NOT NULL, UNIQUE` |
| `password_hash` | `VARCHAR(255)` | `NOT NULL` (BCrypt) |
| `full_name` | `VARCHAR(160)` | `NOT NULL` |
| `role` | `VARCHAR(32)` | `NOT NULL` |
| `is_active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` |
| `created_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |
| `updated_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)` |

#### `medicines`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `medicine_code` | `VARCHAR(40)` | `NOT NULL, UNIQUE` (e.g., `MED-AMOX-500-CAP`) |
| `generic_name` | `VARCHAR(160)` | `NOT NULL` |
| `brand_name` | `VARCHAR(160)` | `NULL` |
| `dosage_form` | `VARCHAR(64)` | `NOT NULL` (e.g., `TABLET`, `CAPSULE`, `VIAL`, `SYRUP`) |
| `strength` | `VARCHAR(64)` | `NOT NULL` (e.g., `500mg`, `100IU/mL`) |
| `unit_of_measure` | `VARCHAR(32)` | `NOT NULL` (e.g., `UNITS`, `VIALS`, `BOTTLES`) |
| `category` | `VARCHAR(80)` | `NOT NULL` (e.g., `ANTIBIOTIC`, `EMERGENCY`, `INSULIN`) |
| `storage_type` | `VARCHAR(32)` | `NOT NULL DEFAULT 'AMBIENT'` |
| `default_safety_stock_qty` | `INT` | `NOT NULL DEFAULT 50, CHECK (default_safety_stock_qty >= 0)` |
| `min_shelf_life_days` | `INT` | `NOT NULL DEFAULT 15, CHECK (min_shelf_life_days >= 0)` |
| `is_active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` |
| `created_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |
| `updated_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)` |

**Canonical Identity Constraint**:
`UNIQUE KEY uk_medicine_identity (generic_name, dosage_form, strength, unit_of_measure)`

#### `hospital_medicine_policies`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id)` |
| `medicine_id` | `BIGINT` | `NOT NULL, FK -> medicines(id)` |
| `safety_stock_qty` | `INT` | `NOT NULL, CHECK (safety_stock_qty >= 0)` |
| `reorder_point_qty` | `INT` | `NOT NULL, CHECK (reorder_point_qty >= 0)` |
| `updated_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)` |

`UNIQUE KEY uk_policy_hosp_med (hospital_id, medicine_id)`

---

### 4.2 Batch Inventory, Ledger & Daily Consumption

#### `inventory_batches`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id)` |
| `medicine_id` | `BIGINT` | `NOT NULL, FK -> medicines(id)` |
| `batch_number` | `VARCHAR(64)` | `NOT NULL` |
| `supplier_name` | `VARCHAR(160)` | `NOT NULL` |
| `manufacturer_name` | `VARCHAR(160)` | `NOT NULL` |
| `manufacture_date` | `DATE` | `NOT NULL` |
| `expiry_date` | `DATE` | `NOT NULL, CHECK (expiry_date > manufacture_date)` |
| `initial_quantity` | `INT` | `NOT NULL, CHECK (initial_quantity >= 0)` |
| `quantity_on_hand` | `INT` | `NOT NULL, CHECK (quantity_on_hand >= 0)` |
| `unit_cost` | `DECIMAL(10,2)` | `NOT NULL DEFAULT 0.00, CHECK (unit_cost >= 0)` |
| `status` | `VARCHAR(24)` | `NOT NULL DEFAULT 'ACTIVE'` |
| `source_transfer_id` | `BIGINT` | `NULL` (populated in Phase 4 when created via QR receipt) |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` (JPA `@Version`) |
| `received_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |
| `created_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |
| `updated_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |

`UNIQUE KEY uk_batch_hosp_med_num (hospital_id, medicine_id, batch_number)`

#### `stock_movements` *(Immutable Audit Ledger)*
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id)` |
| `medicine_id` | `BIGINT` | `NOT NULL, FK -> medicines(id)` |
| `batch_id` | `BIGINT` | `NOT NULL, FK -> inventory_batches(id)` |
| `movement_type` | `VARCHAR(32)` | `NOT NULL` (`OPENING_STOCK`, `PURCHASE_RECEIPT`, `CONSUMPTION`, `ADJUSTMENT`, `EXPIRED_WRITE_OFF`, `TRANSFER_DISPATCH_OUT`, `TRANSFER_RECEIPT_IN`) |
| `quantity_delta` | `INT` | `NOT NULL, CHECK (quantity_delta <> 0)` (positive for inflow, negative for outflow) |
| `balance_after` | `INT` | `NOT NULL, CHECK (balance_after >= 0)` |
| `reference_type` | `VARCHAR(32)` | `NOT NULL` |
| `reference_id` | `BIGINT` | `NULL` |
| `reference_code` | `VARCHAR(80)` | `NULL` |
| `performed_by` | `BIGINT` | `NOT NULL, FK -> users(id)` |
| `notes` | `VARCHAR(255)` | `NULL` |
| `created_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |

#### `daily_consumptions`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id)` |
| `medicine_id` | `BIGINT` | `NOT NULL, FK -> medicines(id)` |
| `consumption_date` | `DATE` | `NOT NULL` |
| `quantity_consumed` | `INT` | `NOT NULL, CHECK (quantity_consumed > 0)` |
| `ward_or_department` | `VARCHAR(100)` | `NULL` |
| `notes` | `VARCHAR(255)` | `NULL` |
| `recorded_by` | `BIGINT` | `NOT NULL, FK -> users(id)` |
| `created_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |

---

### 4.3 Forecasting, Alerts & Redistribution Recommendations

#### `demand_forecasts`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id)` |
| `medicine_id` | `BIGINT` | `NOT NULL, FK -> medicines(id)` |
| `forecast_date` | `DATE` | `NOT NULL` |
| `avg_last_7d` | `DECIMAL(10,2)` | `NOT NULL` |
| `avg_last_28d` | `DECIMAL(10,2)` | `NOT NULL` |
| `avg_daily_demand` | `DECIMAL(10,2)` | `NOT NULL` (`0.7 * avg_last_7d + 0.3 * avg_last_28d`) |
| `predicted_7d_demand` | `DECIMAL(10,2)` | `NOT NULL` |
| `predicted_14d_demand` | `DECIMAL(10,2)` | `NOT NULL` |
| `current_usable_stock` | `INT` | `NOT NULL` |
| `safety_stock_qty` | `INT` | `NOT NULL` |
| `reorder_point_qty` | `INT` | `NOT NULL` |
| `predicted_shortage_qty` | `INT` | `NOT NULL DEFAULT 0` |
| `days_of_cover` | `DECIMAL(10,2)` | `NULL` (`NULL` when `avg_daily_demand == 0`) |
| `confidence_level` | `VARCHAR(20)` | `NOT NULL` (`HIGH`, `MEDIUM`, `LOW`, `UNAVAILABLE`) |
| `history_days_count` | `INT` | `NOT NULL DEFAULT 0` |
| `confidence_reason` | `VARCHAR(255)` | `NULL` |
| `model_version` | `VARCHAR(32)` | `NOT NULL DEFAULT 'WMA_7_28_V1'` |
| `calculated_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |

`UNIQUE KEY uk_forecast_hosp_med_date (hospital_id, medicine_id, forecast_date)`

#### `alerts`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id)` |
| `medicine_id` | `BIGINT` | `NULL, FK -> medicines(id)` |
| `batch_id` | `BIGINT` | `NULL, FK -> inventory_batches(id)` |
| `alert_type` | `VARCHAR(40)` | `NOT NULL` |
| `severity` | `VARCHAR(16)` | `NOT NULL` |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'OPEN'` |
| `title` | `VARCHAR(160)` | `NOT NULL` |
| `message` | `VARCHAR(500)` | `NOT NULL` |
| `is_calculated_estimate` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` (distinguishes forecast-derived alerts such as `STOCKOUT_RISK` from actual stock/expiry alerts) |
| `dedup_key` | `VARCHAR(128)` | `NOT NULL` |
| `acknowledged_by` | `BIGINT` | `NULL, FK -> users(id)` |
| `acknowledged_at` | `TIMESTAMP(3)` | `NULL` |
| `resolved_at` | `TIMESTAMP(3)` | `NULL` |
| `created_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |
| `updated_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)` |

#### `redistribution_recommendations`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `donor_hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id)` |
| `receiver_hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id)` |
| `medicine_id` | `BIGINT` | `NOT NULL, FK -> medicines(id)` |
| `recommended_qty` | `INT` | `NOT NULL, CHECK (recommended_qty > 0)` |
| `donor_usable_stock` | `INT` | `NOT NULL` |
| `donor_safety_stock` | `INT` | `NOT NULL` |
| `receiver_usable_stock` | `INT` | `NOT NULL` |
| `receiver_days_of_cover` | `DECIMAL(10,2)` | `NULL` |
| `distance_km` | `DECIMAL(8,2)` | `NOT NULL` |
| `priority_score` | `DECIMAL(5,2)` | `NOT NULL` |
| `reason_summary` | `VARCHAR(500)` | `NOT NULL` |
| `status` | `VARCHAR(24)` | `NOT NULL DEFAULT 'SUGGESTED'` |
| `generated_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |
| `expires_at` | `TIMESTAMP(3)` | `NOT NULL` |

---

### 4.4 Transfers & QR Verification

#### `transfers`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `transfer_number` | `VARCHAR(40)` | `NOT NULL, UNIQUE` (e.g., `TRF-2026-00012`) |
| `recommendation_id` | `BIGINT` | `NULL, UNIQUE, FK -> redistribution_recommendations(id)` |
| `donor_hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id)` |
| `receiver_hospital_id` | `BIGINT` | `NOT NULL, FK -> hospitals(id), CHECK (donor_hospital_id <> receiver_hospital_id)` |
| `medicine_id` | `BIGINT` | `NOT NULL, FK -> medicines(id)` |
| `requested_qty` | `INT` | `NOT NULL, CHECK (requested_qty > 0)` |
| `dispatched_qty` | `INT` | `NULL` |
| `received_qty` | `INT` | `NOT NULL DEFAULT 0, CHECK (received_qty >= 0)` |
| `status` | `VARCHAR(24)` | `NOT NULL DEFAULT 'REQUESTED'` |
| `priority` | `VARCHAR(16)` | `NOT NULL DEFAULT 'NORMAL'` |
| `reason` | `VARCHAR(255)` | `NULL` |
| `rejection_reason` | `VARCHAR(255)` | `NULL` |
| `cancellation_reason` | `VARCHAR(255)` | `NULL` |
| `receipt_notes` | `VARCHAR(255)` | `NULL` |
| `idempotency_key` | `VARCHAR(100)` | `NULL, UNIQUE` |
| `dispatch_idempotency_key` | `VARCHAR(100)` | `NULL, UNIQUE` |
| `requested_by` | `BIGINT` | `NOT NULL, FK -> users(id)` |
| `approved_by` | `BIGINT` | `NULL, FK -> users(id)` |
| `approved_at` | `TIMESTAMP(3)` | `NULL` |
| `dispatched_by` | `BIGINT` | `NULL, FK -> users(id)` |
| `dispatched_at` | `TIMESTAMP(3)` | `NULL` |
| `received_by` | `BIGINT` | `NULL, FK -> users(id)` |
| `received_at` | `TIMESTAMP(3)` | `NULL` |
| `cancelled_by` | `BIGINT` | `NULL, FK -> users(id)` |
| `cancelled_at` | `TIMESTAMP(3)` | `NULL` |
| `qr_token` | `VARCHAR(64)` | `NULL, UNIQUE` (Opaque Base32 tracking code `MFT-XXXX-XXXX-XXXX` issued at approval) |
| `qr_signature` | `VARCHAR(128)` | `NULL` (HMAC-SHA256 hex computed at dispatch) |
| `qr_verified_at` | `TIMESTAMP(3)` | `NULL` |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` (JPA `@Version`) |
| `created_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |
| `updated_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)` |

#### `transfer_batch_allocations`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `transfer_id` | `BIGINT` | `NOT NULL, FK -> transfers(id) ON DELETE CASCADE` |
| `donor_batch_id` | `BIGINT` | `NOT NULL, FK -> inventory_batches(id)` |
| `receiver_batch_id` | `BIGINT` | `NULL, FK -> inventory_batches(id)` (populated at receipt) |
| `batch_number` | `VARCHAR(64)` | `NOT NULL` |
| `supplier_name` | `VARCHAR(160)` | `NOT NULL` |
| `manufacturer_name` | `VARCHAR(160)` | `NOT NULL` |
| `manufacture_date` | `DATE` | `NOT NULL` |
| `expiry_date` | `DATE` | `NOT NULL` |
| `unit_cost` | `DECIMAL(10,2)` | `NOT NULL` |
| `quantity_allocated` | `INT` | `NOT NULL, CHECK (quantity_allocated > 0)` |
| `quantity_received` | `INT` | `NOT NULL DEFAULT 0` |
| `created_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |

#### `transfer_receipts`
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `BIGINT` | `PK, AUTO_INCREMENT` |
| `transfer_id` | `BIGINT` | `NOT NULL, FK -> transfers(id) ON DELETE CASCADE` |
| `idempotency_key` | `VARCHAR(100)` | `NULL, UNIQUE` |
| `quantity_received` | `INT` | `NOT NULL, CHECK (quantity_received > 0)` |
| `verified_by_qr` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` |
| `received_by` | `BIGINT` | `NOT NULL, FK -> users(id)` |
| `notes` | `VARCHAR(255)` | `NULL` |
| `received_at` | `TIMESTAMP(3)` | `NOT NULL DEFAULT CURRENT_TIMESTAMP(3)` |

---

## 5. Performance & Isolation Indexes

| Table | Index Definition | Purpose |
| :--- | :--- | :--- |
| `inventory_batches` | `(hospital_id, medicine_id, status, expiry_date)` | Fast FEFO batch selection & expiry filtering |
| `inventory_batches` | `(hospital_id, expiry_date, status)` | Near-expiry risk scanning |
| `stock_movements` | `(hospital_id, created_at DESC)` & `(hospital_id, medicine_id, created_at DESC)` | Hospital-isolated ledger history |
| `daily_consumptions` | `(hospital_id, medicine_id, consumption_date DESC)` | Forecasting lookback window (7d / 14d / 30d) |
| `alerts` | `(hospital_id, status, severity, created_at DESC)` | Dashboard active alerts query |
| `alerts` | `(dedup_key, status)` | Deduplicating active alerts |
| `redistribution_recommendations` | `(status, priority_score DESC)` & `(receiver_hospital_id, status)` | Ranked redistribution feed |
| `transfers` | `(donor_hospital_id, status, created_at DESC)` & `(receiver_hospital_id, status, created_at DESC)` | Incoming/outgoing hospital queues |

---

## 6. Referential Integrity, Ledger Coupling & Flyway Plan

1. **Referential Actions**: All parent foreign keys (`hospitals`, `medicines`, `users`, `inventory_batches`) default to `ON DELETE RESTRICT` so historical ledger, transfer, and forecast data can never be orphaned or silently cascaded away. Only `transfer_batch_allocations.transfer_id` uses `ON DELETE CASCADE` (no rows exist prior to dispatch).
2. **Receiver Batch Upsert Rule (`uk_batch_hosp_med_num`)**: Because `(hospital_id, medicine_id, batch_number)` is unique, when a receiving hospital verifies QR receipt for a batch number it already holds, `InventoryService` locks the existing batch row and increments `quantity_on_hand` (and `initial_quantity`, setting `status = 'ACTIVE'`), recording `receiver_batch_id` in `transfer_batch_allocations` and emitting a `TRANSFER_RECEIPT_IN` ledger entry.
3. **Incremental Flyway Migration Plan**:
   - `V1__auth_and_hospitals.sql`: `hospitals`, `users`
   - `V2__catalog_inventory_and_stock_ledger.sql`: `medicines`, `hospital_medicine_policies`, `inventory_batches`, `stock_movements`
   - `V3__consumption_and_alerts.sql`: `daily_consumptions`, `alerts`
   - `V4__demand_forecasts.sql`: `demand_forecasts`
   - `V5__redistribution_and_transfers.sql`: `redistribution_recommendations`, `transfers`, `transfer_batch_allocations`, `transfer_receipts`
