# MediFlow AI — Development Roadmap

> **Execution Model**: Incremental, one phase per task (Vibe-Coding Rule 4)  
> **Priority**: Correctness, usability, and live hackathon demonstration stability  
> **Companion Docs**: [PROJECT_CONTEXT.md](./PROJECT_CONTEXT.md) | [TESTING_STRATEGY.md](./TESTING_STRATEGY.md)

---

## 1. Incremental Phase Plan

```mermaid
flowchart LR
    P0["Phase 0: Docs Baseline"] --> P1["Phase 1: Infra, Auth & Hospitals"]
    P1 --> P2["Phase 2: Catalog, Batches, Ledger & Consumption"]
    P2 --> P3["Phase 3: Forecasting, Shortages & Redistribution"]
    P3 --> P4["Phase 4: Transfers, Approval & QR Verification"]
    P4 --> P5["Phase 5: Alerts, Analytics & Demo Seed"]
    P5 --> P6["Phase 6: E2E Hardening & Hackathon Polish"]
```

---

## 2. Detailed Phase Specifications

### Phase 0 — Documentation & Architecture Baseline *(Current Phase)*
- **Scope**: Author `PROJECT_CONTEXT.md`, `PRODUCT_REQUIREMENTS.md`, `ARCHITECTURE.md`, `DATABASE_SCHEMA.md`, `API_CONTRACT.md`, `TESTING_STRATEGY.md`, and `DEVELOPMENT_ROADMAP.md`.
- **Gate**: Wait for explicit Phase 1 instruction before scaffolding code.

---

### Phase 1 — Infrastructure, Skeleton, Auth & Hospital Management
- **Backend Modules**: `common`, `auth`, `hospital`
- **Deliverables**:
  - `infra/docker-compose.yml` (MySQL 8, Spring Boot backend, React Vite frontend) + `.env.example`.
  - `backend/` Maven + Spring Boot 3.5.x (Java 21) skeleton with Flyway `V1__auth_and_hospitals.sql` (`hospitals`, `users`), `spring.jpa.hibernate.ddl-auto=validate`, global exception handler, `/actuator/health`.
  - Spring Security stateless JWT filter + BCrypt login (`POST /api/v1/auth/login`, `GET /api/v1/auth/me`), user CRUD, hospital CRUD, and `HospitalAccessGuard`.
  - `frontend/` React + TypeScript + Vite + Tailwind CSS shell with Login screen, protected routes, and Hospital/User management views.
- **Verification**: Auth, role authorization, and hospital-isolation tests pass; login + hospital view works end-to-end.

---

### Phase 2 — Medicine Catalog, Batch Inventory, Ledger & Daily Consumption
- **Backend Modules**: `catalog`, `inventory`, `ledger`, `consumption`
- **Deliverables**:
  - Flyway migration for `medicines`, `hospital_medicine_policies`, `inventory_batches`, `inventory_movements`, `daily_consumptions` (including `CHECK` constraints and canonical `uk_medicine_identity`).
  - Master medicine CRUD (`NETWORK_ADMIN`), hospital safety stock policies (`HOSPITAL_ADMIN`).
  - Batch intake (`STOCK_IN`), expired batch write-off (`EXPIRED_WRITE_OFF`), FEFO non-expired batch deduction for daily consumption (`CONSUMPTION_OUT`) with pessimistic locking (`SELECT ... FOR UPDATE`).
  - Frontend views: Master Catalog, Batch Inventory (expiry badges + intake modal), Daily Consumption logger, Immutable Ledger viewer.
- **Verification**: Automated tests verify `BR-01` (no negative inventory), `BR-02` (expired batches excluded), `BR-04` (canonical medicine identity), and `BR-08` (every movement recorded).

---

### Phase 3 — Demand Forecasting, Shortage Detection & Redistribution Recommendations
- **Backend Modules**: `forecasting`, `shortage`, `redistribution`
- **Deliverables**:
  - Flyway migration for `demand_forecasts`, `alerts`, `redistribution_recommendations`.
  - Spring Boot forecasting engine (Weighted Moving Average over historical `daily_consumptions` → `avg_daily_demand`, `predicted_7d_demand`, `predicted_14d_demand`, `days_of_cover`).
  - Shortage & expiry-risk evaluator generating deduplicated `alerts`.
  - Non-mutating redistribution recommendation generator matching shortages to donor surpluses strictly by `medicine_id`, preserving donor `safety_stock_qty`, excluding expired/near-expired batches, and scoring by distance + urgency + expiry rescue.
  - Frontend views: Forecasting & Shortage Risk page + Smart Redistribution Recommendations feed.
- **Verification**: Automated tests verify `BR-02`, `BR-03` (donor safety stock preserved), `BR-04`, and `BR-05` (zero inventory mutations on recommendation generation).

---

### Phase 4 — Transfer Approval Workflow & QR-Based Verification
- **Backend Modules**: `transfer`, `qr`
- **Deliverables**:
  - Flyway migration for `transfers`, `transfer_batch_allocations`.
  - Transfer request creation (manual or from recommendation), authorized donor `HOSPITAL_ADMIN` approve/reject/cancel, atomic dispatch (`APPROVED → DISPATCHED`) deducting FEFO donor batches + writing `TRANSFER_DISPATCH_OUT` + generating `HMAC-SHA256` QR payload.
  - QR receipt verification (`POST /api/v1/transfers/verify-qr`) validating signature, receiver hospital ownership, single-use `qr_verified_at`, non-expired batches, crediting receiver batches + writing `TRANSFER_RECEIPT_IN`.
  - Frontend views: Transfers workflow page (Approve/Reject, Dispatch QR display modal with copyable payload, Receiver QR verification screen).
- **Verification**: Automated tests verify `BR-06`, `BR-07`, `BR-09` (duplicate dispatch/receipt & QR replay blocked with `409`), `BR-10`, and `BR-11` (human approval required).

---

### Phase 5 — Alerts Center, Recharts Analytics Dashboard & Realistic Demo Seed
- **Backend Modules**: `analytics` (+ Flyway demo dataset migration/profile)
- **Deliverables**:
  - Alert feed filtering & acknowledgement (`POST /api/v1/alerts/{id}/acknowledge`).
  - Overview KPIs & Recharts data endpoints (stock health distribution, consumption vs. forecast trend, redistribution impact & wastage prevented).
  - Frontend Dashboard with interactive Recharts visualizations and actionable alert banners.
  - Realistic multi-hospital seed data (`seed-demo` profile / migration) pre-populating hospitals, medicines, 30-day consumption history, critical shortages, near-expiry surplus batches, and ready-to-demo recommendations.
- **Verification**: Full dashboard renders smoothly with zero console/API errors on fresh Docker Compose boot.

---

### Phase 6 — End-to-End Integration, Concurrency Hardening & Hackathon Demo Prep
- **Scope**:
  - Full Testcontainers MySQL 8 integration suite covering all 11 business rules + concurrent dispatch/consumption stress tests.
  - UI responsiveness, empty/error states, clear demo script in `docs/demo-walkthrough.md`.
  - Fresh `docker compose up --build` verification from an empty database.
- **Gate**: All backend `mvn test` and frontend `npm run build` checks pass; full live demo script verified end-to-end.

---

## 3. Technical Risks & Mitigations (Solo Developer Focus)

| Risk | Severity | Mitigation Strategy |
| :--- | :---: | :--- |
| **Concurrent inventory/transfer race conditions** | High | Use InnoDB `SELECT ... FOR UPDATE` (`PESSIMISTIC_WRITE`) in FEFO deduction/dispatch, `@Version` optimistic locking on `transfers`, and MySQL `CHECK (quantity_on_hand >= 0)`. |
| **Donor surplus changes between approval & dispatch** | High | Re-validate `non_expired_stock - qty >= donor_safety_stock` inside the pessimistic lock during `/dispatch`; fail closed with `422 SAFETY_STOCK_VIOLATION`. |
| **Schema drift between Flyway DDL & JPA entities** | Medium | Lock `spring.jpa.hibernate.ddl-auto=validate` from Phase 1 and verify migrations against real MySQL 8 (Testcontainers + Docker Compose). |
| **Hospital isolation bypass (IDOR)** | High | Derive `hospitalId` strictly from JWT `MediFlowPrincipal` inside `HospitalAccessGuard`; require hospital-scoped repository queries and cross-hospital integration tests. |
| **Live hackathon demo webcam / QR scanner failure** | Medium | Render real QR SVG **plus** one-click copyable JSON verification token and paste-to-verify UI fallback so the live demo works reliably on any laptop. |
| **AI-assisted code sprawl / broken working modules** | Medium | Follow Vibe-Coding Rules strictly: inspect files first, implement one phase per task, never rewrite working modules, run `mvn test` and `vite build` after every phase. |

---

## 4. Scope Postponed for a Solo Developer (Post-Hackathon)

To protect delivery quality and demonstration stability within hackathon constraints, the following features are deliberately deferred:

1. **External ML Forecasting Service**: Replace Spring Boot `WMA_V1` with ARIMA/Prophet Python microservice only if multi-year seasonal datasets are introduced post-MVP.
2. **Multi-Item Transfer Manifests**: MVP keeps `1 transfer = 1 medicine_id` (matching recommendations 1:1); bundled multi-SKU carts are postponed.
3. **IoT & External Integrations**: Cold-chain temperature telemetry sensors, external ERP/HL7/FHIR procurement sync, and fleet GPS routing.
4. **Real-Time WebSockets & Messaging Gateways**: Replace simple React refresh/polling with WebSocket STOMP notifications and SMS/email gateways later.
5. **Native Mobile Apps**: Responsive React + Vite web views handle desktop and mobile/tablet QR verification without maintaining separate iOS/Android codebases.

---

## 5. Working Cadence Reminder

- **Do not implement multiple phases at once.**
- Before starting any phase: inspect existing files, re-read the relevant documentation sections, propose a short implementation plan, implement only that phase, run tests/builds, and report exact modified files and actual execution results.
