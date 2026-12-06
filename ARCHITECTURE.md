
# MediFlow AI — Technical Architecture

> **Architecture Pattern**: Modular Monolith (Spring Boot 3.5.x + MySQL 8 + React/Vite SPA)  
> **Companion Docs**: [PROJECT_CONTEXT.md](./PROJECT_CONTEXT.md) | [PRODUCT_REQUIREMENTS.md](./PRODUCT_REQUIREMENTS.md) | [DATABASE_SCHEMA.md](./DATABASE_SCHEMA.md) | [API_CONTRACT.md](./API_CONTRACT.md)

---

## 1. High-Level System Architecture

MediFlow AI is built as a **single Spring Boot 3.5.x modular monolith** (Java 21, Maven) backed by **MySQL 8** and **Flyway**, serving REST APIs to a **React + TypeScript + Vite + Tailwind CSS + Recharts** SPA.

```mermaid
flowchart TB
    UI["React + TypeScript + Vite SPA (Tailwind CSS + Recharts)"]

    subgraph Backend["backend/ (Spring Boot 3.5.x Modular Monolith - Java 21)"]
        Sec["Security Layer (JwtAuthFilter + RBAC + HospitalAccessGuard)"]
        Ctrl["REST Controllers (/api/v1/* + Jakarta Validation)"]
        subgraph Modules["12 Domain Modules (com.mediflow.*)"]
            Core["auth, hospital, catalog, inventory, ledger, consumption"]
            Intel["forecasting, shortage, redistribution"]
            Flow["transfer, qr, analytics"]
        end
        Repo["Spring Data JPA / Hibernate Repositories"]
    end

    DB[("MySQL 8 (InnoDB + Flyway Migrations)")]

    UI -->|"REST JSON + Bearer JWT"| Sec
    Sec --> Ctrl
    Ctrl --> Modules
    Modules --> Repo
    Repo -->|"ACID Transactions + Row Locks"| DB
```

### Why Modular Monolith (Zero Microservices)
1. **Single ACID Transaction Boundary**: Stock intake, daily consumption, transfer dispatch, and QR receipt mutate `inventory_batches`, `transfers`, and `stock_movements` in one relational transaction—eliminating distributed sagas and partial writes.
2. **Solo Developer Efficiency**: One Maven build, one deployable JAR, shared domain types, and trivial local debugging.
3. **Strict Internal Boundaries**: Each of the 12 core capabilities is isolated in its own `com.mediflow.<module>` package, communicating via service interfaces and DTOs.

---

## 2. Planned Monorepo & Package Structure

```text
MediFlow/
├── backend/
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/mediflow/
│       │   ├── MediFlowApplication.java
│       │   ├── common/
│       │   │   ├── config/        # SecurityConfig, CorsConfig, ClockConfig, AppProperties
│       │   │   ├── exception/     # GlobalExceptionHandler, BusinessException, ErrorCode
│       │   │   ├── security/      # JwtService, JwtAuthFilter, MediFlowPrincipal, HospitalAccessGuard
│       │   │   └── web/           # ApiResponse, PageResponse, RequestIdFilter
│       │   ├── auth/              # Authentication & user management
│       │   ├── hospital/          # Hospitals & hospital_medicine_policies
│       │   ├── catalog/           # Canonical medicines catalog
│       │   ├── inventory/         # Batch stock, expiry enforcement, FEFO allocator
│       │   ├── ledger/            # Append-only InventoryMovement ledger service
│       │   ├── consumption/       # Daily consumption logging + FEFO deduction
│       │   ├── forecasting/       # WMA_V1 demand forecasting engine
│       │   ├── shortage/          # Shortage & expiry-risk evaluator + alert generation
│       │   ├── redistribution/    # Read-only surplus/shortage matcher & scorer
│       │   ├── transfer/          # Transfer request, approval, dispatch, receipt
│       │   ├── qr/                # HMAC-SHA256 QR payload signer & verifier
│       │   └── analytics/         # Alerts API & Recharts KPI/chart aggregations
│       └── resources/
│           ├── application.yml
│           └── db/migration/      # Flyway DDL & demo seed migrations
├── frontend/
│   └── src/
│       ├── api/                   # Typed HTTP client & endpoint wrappers
│       ├── auth/                  # AuthProvider, role/hospital route guards
│       ├── components/            # App shell, tables, QR display/verify modals
│       ├── pages/                 # Dashboard, Inventory, Consumption, Forecasting, Redistribution, Transfers, Ledger, Admin
│       └── types/                 # TypeScript DTO types matching API_CONTRACT.md
├── infra/
│   └── docker-compose.yml         # MySQL 8, Backend, Frontend containers
└── docs/
    ├── setup.md                   # Local, Docker & environment runbook
    ├── DEMO_SCRIPT.md             # Step-by-step live hackathon demo script
    └── TESTING_REPORT.md          # Executed verification matrix & test counts
```

---

## 3. Hospital-Level Data Isolation Architecture

1. **Authenticated Principal**: `JwtAuthFilter` validates the Bearer JWT and populates `MediFlowPrincipal(userId, email, role, hospitalId)`.
2. **Scope Enforcement (`HospitalAccessGuard`)**:
   - `resolveHospitalId(Long requestedHospitalId)`:
     - If `principal.role() == NETWORK_ADMIN`, returns `requestedHospitalId` (or `null` for network-wide views).
     - Otherwise, ignores or rejects (`403 HOSPITAL_ACCESS_DENIED`) any `requestedHospitalId != principal.hospitalId()` and enforces `principal.hospitalId()`.
   - `assertHospitalAccess(Long targetHospitalId)`: throws `HOSPITAL_ACCESS_DENIED` (`403`) if a hospital-scoped user attempts to access another hospital's record.
   - `assertTransferParticipant(Transfer t)`: permits access only if `principal.role() == NETWORK_ADMIN` or `principal.hospitalId()` equals `t.donorHospitalId` or `t.receiverHospitalId`.
3. **Repository Scoping**: All private hospital queries take `hospitalId` explicitly (e.g., `findByIdAndHospitalId(id, hospitalId)`), preventing IDOR across hospitals.

---

## 4. Inventory Ledger Design (`ledger` + `inventory`)

### 4.1 Immutable Ledger Invariant
- `inventory_movements` is **write-once / append-only**; repositories expose only `save` and `find*` methods (no update or delete).
- Every stock mutation executes inside `@Transactional` alongside a pessimistic row lock (`@Lock(LockModeType.PESSIMISTIC_WRITE)`) on `inventory_batches`:
  1. Lock target batch row(s) (`SELECT ... FROM inventory_batches ... FOR UPDATE`).
  2. Verify `batch.quantityOnHand + delta >= 0` and expiry constraints.
  3. Update `inventory_batches.quantity_on_hand` (and set `status = 'DEPLETED'` if `0`).
  4. Insert `inventory_movements` row with exact `quantity_delta`, `balance_after`, `reference_type`, `reference_id`, `performed_by`.

### 4.2 Movement Types & Sign Convention

| `movement_type` | `quantity_delta` Sign | Triggering Operation | `reference_type` |
| :--- | :---: | :--- | :--- |
| `STOCK_IN` | `+` | New batch intake | `BATCH_INTAKE` |
| `CONSUMPTION_OUT` | `-` | Daily consumption logging (FEFO per batch) | `DAILY_CONSUMPTION` |
| `TRANSFER_DISPATCH_OUT` | `-` | Donor transfer dispatch (FEFO per batch) | `TRANSFER` |
| `TRANSFER_RECEIPT_IN` | `+` | Receiver QR verification receipt (per allocated batch) | `TRANSFER` |
| `EXPIRED_WRITE_OFF` | `-` | Marking expired batch as `EXPIRED` | `EXPIRY_CHECK` |
| `ADJUSTMENT` | `+/-` | Authorized reconciliation adjustment | `ADJUSTMENT` |

### 4.3 Multi-Batch FEFO Split & Reconciliation
- When a consumption or dispatch of `Q` units spans multiple non-expired batches (`B1` expiring sooner with `40` units, `B2` with `60` units for `Q = 70`), `InventoryService` deducts `40` from `B1` (`balance_after = 0`) and `30` from `B2` (`balance_after = 30`), writing **two** ledger rows (`-40` for `B1`, `-30` for `B2`).
- **Ledger Integrity Equation**: For every batch $b$, $\sum \text{quantity\_delta}_b \equiv b.\text{quantity\_on\_hand}$ at all times.

---

## 5. Demand Forecasting Algorithm (`forecasting` & `shortage`)

All forecasting runs deterministically inside Spring Boot (`DemandForecastingService`) with zero external ML service dependencies.

### 5.1 Weighted Moving Average (`WMA_7_28_V1`)
For each `(hospital_id, medicine_id)` on `forecast_date = today`:
1. **Calendar Series Construction (28-Day Lookback)**: Query `daily_consumptions` over `[today - 27 days, today]`. Aggregate by date and **zero-fill** missing days (`0` units).
2. **Window Averages**:
   - $A_7$ = average daily consumption over the trailing 7 days (`[today - 6, today]`)
   - $A_{28}$ = average daily consumption over the trailing 28 days (`[today - 27, today]`)
3. **Weighted Forecast**:
   - $\text{avgDailyDemand} = 0.7 \times A_7 + 0.3 \times A_{28}$
   - If zero consumption records exist in the trailing 28-day window: mark `confidence_level = UNAVAILABLE`, `avgDailyDemand = 0.00`, `days_of_cover = NULL`.
   - If active consumption days $< 7$ or history span $< 14$ days: compute WMA and mark `confidence_level = LOW` (with `MEDIUM` for 14–27d span and `HIGH` for $\ge 28\text{d}$ span with $\ge 14$ active days).
4. **Horizon Projections, Reorder Point & Predicted Shortage**:
   - $\text{predicted\_7d\_demand} = \text{avgDailyDemand} \times 7$
   - $\text{predicted\_14d\_demand} = \text{avgDailyDemand} \times 14$
   - $\text{current\_usable\_stock} = \sum_{b \in \text{ACTIVE},\, b.\text{expiry} > \text{today}} b.\text{quantityOnHand}$
   - $\text{days\_of\_cover} = \frac{\text{current\_usable\_stock}}{\text{avgDailyDemand}}$ when $\text{avgDailyDemand} > 0$, else `NULL`
   - $\text{reorder\_point\_qty} =$ `hospital_medicine_policies.reorder_point_qty` if configured, else $\text{SafetyStock} + \lceil \text{LeadTimeDays} \times \text{avgDailyDemand} \rceil$ (default `LeadTimeDays = 5`)
   - $\text{predicted\_shortage\_qty} = \max\big(0,\; \max(\text{reorder\_point\_qty},\; \lceil \text{predicted\_14d\_demand} \rceil) - \text{current\_usable\_stock}\big)$
5. **Held-Out Evaluation (Walk-Forward Backtest)**:
   - Without future leakage, for each held-out day $d$ in the trailing holdout window (after $\ge 14$ warm-up days), predict $\hat{y}_d$ strictly from $[d - 28, d - 1]$ consumption and compute $\text{MAE}$ and non-zero-actual $\text{MAPE}$ (or return `INSUFFICIENT_HISTORY` when history is too short).

### 5.2 Shortage & Expiry-Risk Classification
- **Shortage Severity**:
  - `CRITICAL`: `current_usable_stock == 0` OR `current_usable_stock < safety_stock_qty` OR (`days_of_cover != null && days_of_cover < 3.0`)
  - `HIGH`: `days_of_cover != null && days_of_cover < 7.0`
  - `MEDIUM`: `days_of_cover != null && days_of_cover < 14.0`
- **Expiry Risk (`EXPIRY_RISK`)**: Active batch expires within 30 days AND `expiring_30d_qty > predicted_30d_demand` (`avgDailyDemand * 30`).

---

## 6. Medicine Redistribution Algorithm (`redistribution`)

Executed strictly in read-only mode against inventory (`0` stock changes; writes only `SUGGESTED` rows in `redistribution_recommendations`):

1. **Group Strictly by Exact `medicine_id` & Canonical Identity**: Never match across different strengths, dosage forms, or unit measures.
2. **Compute Protected Reserve & Donor Surplus**:
   - $\text{ProtectedStock} = \max(\text{MinimumStock},\; \lceil \text{avgDailyDemand} \times (\text{LeadTimeDays} + \text{SafetyStockDays}) \rceil)$
   - Include only `ACTIVE` batches where `expiry_date > today`; eligible shipping batches require `expiry_date > today + max(minShelfLifeDays, 15)`.
   - $\text{DonorSurplus} = \max(0,\; \text{DonorUsableStock} - \text{DonorProtectedStock})$
   - Hospitals with $\text{DonorSurplus} \le 0$ or zero eligible shelf-life batches are ineligible as donors.
3. **Compute Destination Deficit**:
   - $\text{TargetStock} = \max(\text{ProtectedStock},\; \text{ReorderPoint},\; \lceil \text{avgDailyDemand} \times 14 \rceil)$
   - $\text{DestinationDeficit} = \max(0,\; \text{TargetStock} - \text{DestinationUsableStock})$
   - Only hospitals carrying/consuming the medicine with $\text{DestinationDeficit} > 0$ enter the receiver queue, sorted by urgency (`CRITICAL` first, lowest `days_of_cover`).
4. **Greedy Virtual Matching, FEFO & Proximity Tie-Breaking**:
   - Prioritize eligible donor batches using **FEFO** (`expiry_date ASC`) and rank eligible donors by priority score with **hospital proximity (`distanceKm ASC`) as tie-breaker**.
   - $\text{RecommendedQty} = \min(\text{DonorSurplus},\; \text{DestinationDeficit},\; \text{EligibleBatchQty})$ using in-memory virtual balances only so donor inventory is never mutated at recommendation time.
   - Persist `SUGGESTED` recommendation with human-readable `reason_summary`.

---

## 7. Transfer State Machine & QR Verification (`transfer` + `qr`)

```mermaid
stateDiagram-v2
    [*] --> REQUESTED : "Manual or from SUGGESTED recommendation"
    REQUESTED --> APPROVED : "Donor HOSPITAL_ADMIN approves (generates opaque tracking code; 0 stock change)"
    REQUESTED --> REJECTED : "Donor HOSPITAL_ADMIN rejects"
    REQUESTED --> CANCELLED : "Participating Admin / requester cancels"
    APPROVED --> DISPATCHED : "Donor PHARMACIST/ADMIN verifies code & dispatches (Deducts FEFO stock + HMAC signature)"
    APPROVED --> CANCELLED : "Participating Admin / requester cancels before dispatch"
    DISPATCHED --> PARTIALLY_RECEIVED : "Receiver verifies QR/code partial receipt (Credits partial qty)"
    DISPATCHED --> RECEIVED : "Receiver verifies QR/code full receipt (Credits stock)"
    PARTIALLY_RECEIVED --> PARTIALLY_RECEIVED : "Subsequent partial receipt"
    PARTIALLY_RECEIVED --> RECEIVED : "Final receipt / QR verify (cumulative == dispatched)"
```

### State Transition & Guard Table

| From State | Action / Endpoint | Authorized Actor | Mandatory Guards | Atomic DB Side Effects | To State |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `(none)` | `POST /transfers` | `PHARMACIST` / `HOSPITAL_ADMIN` | `donor != receiver`; `qty > 0`; `idempotency_key` unused; valid `medicine_id` | Insert `transfers` (`REQUESTED`); mark recommendation `CONVERTED` | `REQUESTED` |
| `REQUESTED` | `POST /transfers/{id}/approve` | Donor `HOSPITAL_ADMIN` only | Non-expired donor stock minus `requestedQty >= safetyStockQty` | Set `approved_by`, `approved_at`, generate opaque `qr_token` (`MFT-XXXX-XXXX-XXXX`), increment `version` (0 stock change) | `APPROVED` |
| `REQUESTED` | `POST /transfers/{id}/reject` | Donor `HOSPITAL_ADMIN` only | `rejectionReason` non-blank | Set `rejection_reason`, increment `version` | `REJECTED` |
| `REQUESTED`/`APPROVED` | `POST /transfers/{id}/cancel` | Participating `HOSPITAL_ADMIN` / requester | Not yet `DISPATCHED` | Update `status = CANCELLED`, increment `version` (0 stock change) | `CANCELLED` |
| `APPROVED` | `POST /transfers/{id}/dispatch` or `POST /transfers/track/{code}/dispatch` | Donor `PHARMACIST` / `HOSPITAL_ADMIN` | Verify `trackingCode` (if supplied); lock donor FEFO non-expired batches; remaining usable `>= safetyStockQty` | Deduct donor batches, insert `transfer_batch_allocations`, insert `TRANSFER_DISPATCH_OUT` ledger rows, compute `qr_signature` | `DISPATCHED` |
| `DISPATCHED`/`PARTIALLY_RECEIVED` | `POST /transfers/track/{code}/receive` or `POST /transfers/verify-qr` | Receiver `PHARMACIST` / `HOSPITAL_ADMIN` | Hospital isolation (`receiverHospitalId`); `trackingCode` match (or constant-time `HMAC-SHA256` match); `quantityReceived <= remainingQty`; allocated batches not expired | Upsert receiver `inventory_batches`, insert `transfer_receipts` & `TRANSFER_RECEIPT_IN` ledger rows, set `qr_verified_at`, update `received_qty` | `PARTIALLY_RECEIVED` / `RECEIVED` |

---

## 8. Security Requirements

1. **Stateless JWT Authentication**: `SessionCreationPolicy.STATELESS`; HS256 secret ≥ 256 bits injected via environment variable (`JWT_SECRET`).
2. **Password Security**: BCrypt hashing (strength ≥ 10); password hashes never serialized in API responses.
3. **Method & Route Authorization**: Global deny-by-default (`anyRequest().authenticated()` except `/api/v1/auth/login` and `/actuator/health`) + `@PreAuthorize` + programmatic `HospitalAccessGuard`.
4. **Opaque QR Codes & Verification Integrity**:
   - Approved transfers generate a CSPRNG Base32 opaque tracking code (`MFT-XXXX-XXXX-XXXX`) and encode **only** the tracking path URL (`.../transfers/track/{code}`) in the QR image—never embedding hospital names, medicine identities, batch numbers, quantities, or secrets inside the QR code.
   - `GET /api/v1/transfers/track/{code}` enforces hospital-level data isolation (`403 Forbidden` if caller is not `NETWORK_ADMIN`, donor, or receiver).
   - Dispatch computes an HMAC-SHA256 signature over `transferId|transferNumber|donorHospitalId|receiverHospitalId|qrToken|dispatchedAtMillis` using `QR_HMAC_SECRET`; constant-time comparison (`MessageDigest.isEqual`) protects signature verification, and `@Version` + idempotency keys + `SELECT ... FOR UPDATE` prevent duplicate processing.
5. **Input & Transport Hygiene**: Jakarta Bean Validation on all DTOs, parameterized JPA queries (no string-concatenated SQL), strict CORS allowlist for Vite frontend origin, and no PHI/secrets in logs.
