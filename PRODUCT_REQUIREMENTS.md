# MediFlow AI — Product Requirements Document (PRD)

> **Problem Statement**: P5 — Smart healthcare logistics platform for real-time drug inventory and distribution management  
> **Architecture Model**: Modular Monolith (Java 21 / Spring Boot 3.5.x / MySQL 8 / React + TypeScript + Vite)  
> **Companion Docs**: [PROJECT_CONTEXT.md](./PROJECT_CONTEXT.md) | [ARCHITECTURE.md](./ARCHITECTURE.md) | [DATABASE_SCHEMA.md](./DATABASE_SCHEMA.md) | [API_CONTRACT.md](./API_CONTRACT.md)

---

## 1. Problem Analysis & Product Goals

Outpatient and inpatient hospital pharmacies frequently suffer from **simultaneous stockouts and expiry wastage** across the same healthcare network:
- **Localized Stockouts**: Sudden patient surges deplete critical drugs at Hospital A while Hospital B holds surplus stock of the exact same medicine.
- **Expiry Blindness**: Without batch-level FEFO (First-Expired, First-Out) tracking, near-expiry batches sit unused while newer stock is dispensed.
- **Uncontrolled Transfers**: Informal phone/spreadsheet transfers lack donor safety-stock guardrails, authorization trails, and verifiable receipt confirmation.

### Product Objectives
1. Provide real-time **batch-wise inventory visibility** with strict expiry enforcement and an immutable stock ledger.
2. Forecast short-term drug demand from daily consumption logs and surface **proactive shortage and expiry alerts**.
3. Generate **non-mutating, safety-preserving redistribution recommendations** matched by exact medicine identity.
4. Enforce **human-approved, QR-verified transfer execution** where donor stock drops only at dispatch and receiver stock rises only upon receipt.

---

## 2. Four User Roles & Access Permissions

| Role | Scope | Primary Responsibilities |
| :--- | :--- | :--- |
| `NETWORK_ADMIN` | All Hospitals (Network-Wide) | Register/manage hospitals, maintain canonical medicine catalog, monitor cross-hospital shortages/analytics, trigger & inspect network redistribution recommendations. |
| `HOSPITAL_ADMIN` | Own `hospital_id` only | Manage hospital staff (`PHARMACIST`, `ANALYST`), configure hospital safety-stock policies, **approve/reject** redistribution transfers, view hospital inventory/alerts/analytics. |
| `PHARMACIST` | Own `hospital_id` only | Intake medicine batches, write off expired batches, log daily consumption, request transfers, **dispatch** approved outgoing transfers (QR generation), **verify QR** receipt of incoming transfers. |
| `ANALYST` | Own `hospital_id` only | Read-only visibility across hospital batch inventory, movement ledger, consumption logs, forecasts, alerts, transfers, and analytics dashboards. |

### Granular Permission Matrix

| Capability / Operation | `NETWORK_ADMIN` | `HOSPITAL_ADMIN` | `PHARMACIST` | `ANALYST` |
| :--- | :---: | :---: | :---: | :---: |
| Create / Update Hospitals | Yes | Own info only | No | No |
| Manage Master Medicine Catalog | Yes | Read-only | Read-only | Read-only |
| Configure Hospital Safety Stock Policies | No | Own hospital | Read-only | Read-only |
| Manage Users | All hospitals | Own hospital (`PHARMACIST`/`ANALYST`) | Self (`/auth/me`) | Self (`/auth/me`) |
| Intake Stock Batches / Write Off Expired | No | Own hospital | Own hospital | No |
| Log Daily Consumption | No | Own hospital | Own hospital | No |
| View Inventory & Movement Ledger | All hospitals | Own hospital | Own hospital | Own hospital |
| Trigger Forecast & Shortage Evaluation | All / Any hospital | Own hospital | Own hospital | No |
| Generate Redistribution Recommendations | Network-wide | Involving own hospital | Involving own hospital | No |
| Request / Cancel Transfer | No | Participating hospital | Participating hospital | No |
| **Approve / Reject Outgoing Transfer** | **No** | **Donor hospital only** | **No** | **No** |
| **Dispatch Approved Transfer (QR Gen)** | **No** | **Donor hospital** | **Donor hospital** | **No** |
| **Verify QR Receipt (Credit Stock)** | **No** | **Receiver hospital** | **Receiver hospital** | **No** |
| Acknowledge Alerts & View Analytics | All hospitals | Own hospital | Own hospital | Own hospital (view only) |

> **Separation of Duties**: A `PHARMACIST` can initiate and dispatch transfers, while **authorized human approval** (`REQUESTED → APPROVED`) is restricted strictly to the donor hospital's `HOSPITAL_ADMIN`.

---

## 3. Hospital-Level Data Isolation Rules

1. **JWT-Derived Tenant Context**: Every non-`NETWORK_ADMIN` user belongs to exactly one `hospital_id` embedded inside the signed JWT. Client-supplied `hospitalId` parameters cannot override this boundary.
2. **Private Hospital Data**: `inventory_batches`, `inventory_movements`, `daily_consumptions`, `demand_forecasts`, `hospital_medicine_policies`, and `alerts` are strictly scoped to the caller's `hospital_id`. Cross-hospital reads or mutations return `403 HOSPITAL_ACCESS_DENIED` or `404 RESOURCE_NOT_FOUND`.
3. **Controlled Transfer & Recommendation Visibility**:
   - `redistribution_recommendations` are visible to `NETWORK_ADMIN` and to the named `donor_hospital_id` / `receiver_hospital_id` (exposing aggregate recommendation summary only—not arbitrary donor batch internals).
   - `transfers` are visible only to `NETWORK_ADMIN` and the two participating hospitals (`donor_hospital_id` or `receiver_hospital_id`), with state-transition actions strictly split by donor vs. receiver role.

---

## 4. Functional Requirements (12 Core Modules)

1. **`FR-AUTH` Authentication & Role Management**: Email/BCrypt password login, JWT token issuance (`userId`, `role`, `hospitalId`), active-status enforcement, user provisioning.
2. **`FR-HOSP` Hospital Management**: Hospital registry (`hospital_code`, `city`, `state`, `latitude`, `longitude`) and per-hospital `safety_stock_qty` / `reorder_point_qty` policy overrides.
3. **`FR-CAT` Medicine Catalog**: Canonical medicine master enforcing unique `(generic_name, dosage_form, strength, unit_of_measure)` so all hospitals match medicines by **exact medicine identity**.
4. **`FR-INV` Batch-Wise Inventory**: Batch intake (`batch_number`, `expiry_date`, `quantity_on_hand`), expiry status tracking, non-negative constraints, FEFO ordering, expired stock write-off.
5. **`FR-LEDGER` Inventory Movement Ledger**: Immutable append-only `inventory_movements` recording `STOCK_IN`, `CONSUMPTION_OUT`, `TRANSFER_DISPATCH_OUT`, `TRANSFER_RECEIPT_IN`, `EXPIRED_WRITE_OFF`, and `ADJUSTMENT` in the same SQL transaction as every stock change.
6. **`FR-CONS` Daily Consumption Tracking**: Log daily consumption per `(hospital_id, medicine_id, consumption_date)`; atomically deduct non-expired batches in FEFO order and emit `CONSUMPTION_OUT` ledger rows.
7. **`FR-FORE` Demand Forecasting**: Calculate `avg_daily_demand`, `predicted_7d_demand`, `predicted_14d_demand`, and `days_of_cover` from recent daily consumptions using Weighted Moving Average (`WMA_V1`).
8. **`FR-SHORT` Shortage Detection**: Classify medicine health (`CRITICAL`, `HIGH`, `MEDIUM`, `EXPIRY_RISK`) against safety stock and `days_of_cover`, creating deduplicated `alerts`.
9. **`FR-REDIS` Smart Redistribution Recommendations**: Match shortages to donor surpluses by exact `medicine_id` without mutating inventory, respecting `expiry_date > today + min_shelf_life_days` and preserving `donor_safety_stock_qty`, ranked by urgency, distance, surplus, and expiry-rescue bonus.
10. **`FR-TRANS` Transfer Approval & Tracking**: Full human-approved transfer workflow (`REQUESTED → APPROVED/REJECTED → DISPATCHED → RECEIVED`, plus `CANCELLED`), optimistic locking (`@Version`), idempotency keys, donor deduction at dispatch, and receiver credit at receipt.
11. **`FR-QR` QR-Based Transfer Verification**: Generate `HMAC-SHA256` signed QR payload at dispatch; verify signature, receiver identity, non-expired batches, and single-use `qr_verified_at` at receipt.
12. **`FR-ANALYT` Alerts & Analytics**: Filter/acknowledge alerts and serve KPI summary + Recharts time-series/distribution datasets.

---

## 5. Non-Functional Requirements (NFRs)

| Category | ID | Specification |
| :--- | :--- | :--- |
| **Data Integrity** | `NFR-INT-01` | Zero negative stock balances (`CHECK (quantity_on_hand >= 0)` + pessimistic row locks); 100% stock changes backed by `inventory_movements`. |
| **Security** | `NFR-SEC-01` | Stateless JWT (`HMAC-SHA256`), BCrypt cost ≥ 10, role + hospital isolation guards, signed QR verification tokens, zero secrets in repo. |
| **Performance** | `NFR-PERF-01` | P95 < 300 ms for inventory, ledger, forecast, and recommendation APIs across 50 hospitals / 5,000 batches. |
| **Reliability & Idempotency** | `NFR-REL-01` | Duplicate transfer requests, dispatches, or QR receipts fail safely (`409 CONFLICT`) with zero duplicate stock mutations. |
| **Usability & Demo Stability** | `NFR-UX-01` | Clean Tailwind + Recharts UI, seeded multi-hospital hackathon scenario, QR view + copyable verification payload fallback. |

---

## 6. Critical Edge Cases

| Edge Case | Required System Behavior |
| :--- | :--- |
| **Expired batch present in donor stock** | Excluded from consumption, excluded from transferable surplus calculation, excluded from FEFO dispatch; if all batches expired → `422 EXPIRED_BATCH_PROHIBITED` / `INSUFFICIENT_USABLE_STOCK`. |
| **Batch expires while transfer is in transit** | During `verify-qr`, system checks `allocation.expiryDate > today`. Expired in-transit stock is blocked from normal active stock or flagged for quarantine/rejection (`422 EXPIRED_BATCH_PROHIBITED`). |
| **Donor stock consumed between Approval & Dispatch** | Dispatch re-evaluates `remaining_non_expired_stock >= donor_safety_stock_qty` inside pessimistic lock; if breached, dispatch aborts with `422 SAFETY_STOCK_VIOLATION` and leaves stock untouched. |
| **Consumption or dispatch spans multiple FEFO batches** | Allocator splits quantity across earliest-expiring non-expired batches (`B1`, then `B2`); emits one `inventory_movements` row per batch. If sum of usable batches `< qty`, entire transaction rolls back (`422 INSUFFICIENT_USABLE_STOCK`). |
| **Receiver already owns same `(hospital_id, medicine_id, batch_number)`** | QR receipt upserts (locks and increments existing batch `quantity_on_hand`) instead of failing on `uk_batch_hosp_med_num`. |
| **Zero historical consumption (`avg_daily_demand == 0`)** | Forecasting sets `days_of_cover = NULL` (never divides by zero); shortage detector relies on `usable_stock < safety_stock_qty` only. |
| **Concurrent dispatch or double QR scan** | `@Version` optimistic lock + `qr_verified_at IS NULL` check guarantees exactly one execution succeeds; second call returns `409 DUPLICATE_TRANSFER_OPERATION` / `409 QR_ALREADY_VERIFIED`. |
| **Same-hospital transfer attempt** | Rejected at DTO validation (`400`) and MySQL `CHECK (donor_hospital_id <> receiver_hospital_id)`. |

---

## 7. Scope Postponed for a Solo Developer (Out-of-Scope for Hackathon MVP)

- External ML Python forecasting microservices (forecasting remains clean deterministic Java inside Spring Boot).
- IoT cold-chain temperature sensor streams and GPS fleet vehicle tracking.
- HL7/FHIR/ERP procurement integrations and automated vendor purchase orders.
- Multi-medicine consolidated manifests per transfer (MVP models 1 canonical `medicine_id` per transfer, matching recommendations 1:1).
- Native mobile barcode/camera scanner apps and SMS/email gateway integrations.
