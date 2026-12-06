# MediFlow AI — Intelligent Healthcare Supply Chain & Medicine Redistribution Platform

> **Problem Statement P5:** Smart Healthcare Logistics Platform for Real-Time Drug Inventory and Distribution Management  
> **Architecture:** Modular Monolith (`Java 21` · `Spring Boot 3.5` · `MySQL 8` · `Flyway` · `React` · `TypeScript` · `Tailwind CSS` · `Recharts`)

MediFlow AI prevents hospital stockouts and rescues near-expiry pharmaceuticals across connected healthcare facilities through FEFO batch accounting, immutable stock ledgers, deterministic Weighted Moving Average demand forecasting, safety-stock-preserving redistribution matching, and opaque QR-verified inter-hospital transfers.

---

## Core Capabilities

1. **Authentication & Strict RBAC (`NETWORK_ADMIN`, `HOSPITAL_ADMIN`, `PHARMACIST`, `ANALYST`):** Stateless JWT authentication with strict hospital-level data isolation enforced via `HospitalAccessGuard` and scoped repository queries.
2. **Canonical Medicine Catalog & Batch Inventory:** Exact medicine identity matching (`genericName`, `dosageForm`, `strength`, `unitOfMeasure`), supplier/manufacturer lot metadata, invalid-date rejection, and atomic FEFO (First-Expired, First-Out) deductions.
3. **Immutable Stock Ledger (`stock_movements`):** Every opening balance, purchase receipt, daily consumption, adjustment, transfer dispatch (`TRANSFER_DISPATCH_OUT`), transfer receipt (`TRANSFER_RECEIPT_IN`), and expired write-off emits an append-only ledger entry within the same database transaction and pessimistic lock (`SELECT ... FOR UPDATE`), prohibiting negative inventory.
4. **Daily Consumption & Automated Alert Engine:** Scheduled and on-demand detection across five alert categories (`LOW_STOCK`, `STOCKOUT_RISK`, `EXPIRING_SOON`, `EXPIRED_BATCH`, `CRITICAL_INVENTORY`) with deduplication and automatic resolution on replenishment.
5. **Demand Forecasting (`WMA_7_28_V1`):** Predicts daily/7-day/14-day demand via `0.7 × avg(last 7d) + 0.3 × avg(last 28d)`, derives days of cover, reorder points, and projected shortages, enforces confidence tiers (`HIGH`, `MEDIUM`, `LOW`, `UNAVAILABLE`), and computes leak-free walk-forward `MAE` / `MAPE` metrics.
6. **Smart Redistribution Engine:** Computes donor protected stock (`MAX(safetyStock, dailyDemand × (leadTime + safetyDays))`), respects exact medicine identity, excludes expired/insufficient-shelf-life batches, prioritizes FEFO near-expiry rescues with Haversine distance tie-breaking, and produces explainable recommendations **without altering inventory**.
7. **Transfer Workflow & Non-Sensitive Opaque QR Verification:** State machine (`REQUESTED → APPROVED → DISPATCHED → PARTIALLY_RECEIVED / RECEIVED` plus `REJECTED` / `CANCELLED`), generating an opaque CSPRNG code (`MFT-XXXX-XXXX-XXXX`) at approval whose QR encodes **only** the tracking URL (`/transfers/track/{code}`). Supports browser camera scanning (`getUserMedia` + `jsQR`), manual transfer-code fallback, HMAC-SHA256 verification, idempotency protection, and partial receipts.

---

## System Architecture Diagram

```mermaid
flowchart TB
    UI["React + TypeScript + Vite SPA (Tailwind CSS + Recharts + jsQR)"]

    subgraph Backend["backend/ (Spring Boot 3.5.x Modular Monolith · Java 21)"]
        Sec["Spring Security (JwtAuthFilter + RBAC + HospitalAccessGuard)"]
        Ctrl["REST Controllers (/api/v1/* + Bean Validation + Idempotency)"]
        subgraph Domain["Modular Domain Packages (com.mediflow.*)"]
            Core["auth · hospital · catalog · inventory · ledger · consumption"]
            Intel["forecasting · alert · redistribution · analytics"]
            Flow["transfer · qrSigner (HMAC-SHA256 + CSPRNG Base32)"]
        end
        Repo["Spring Data JPA / Hibernate (Pessimistic Locking + @Version)"]
    end

    DB[("MySQL 8 / InnoDB + Flyway Migrations V1–V5")]

    UI -->|"HTTPS/REST JSON + Bearer JWT"| Sec
    Sec --> Ctrl
    Ctrl --> Domain
    Domain --> Repo
    Repo -->|"ACID Transactions + SELECT FOR UPDATE"| DB
```

---

## Database Entity Relationship Diagram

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

## Quick Start

> Complete setup details and production instructions are in [`docs/setup.md`](docs/setup.md).

### 1. Configure Environment Variables (No Committed Secrets)

```bash
cp .env.example .env
```

Edit `.env` to set non-placeholder values for `DB_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `JWT_SECRET` (>= 32 chars), `QR_HMAC_SECRET` (>= 32 chars), and `DEMO_USER_PASSWORD` (used to seed the synthetic 3-hospital hackathon accounts).

### 2. Run with Docker Compose (Production Stack: MySQL 8 + Spring Boot + Nginx/React)

```bash
docker compose --env-file .env up --build -d
```

Access the application at `http://localhost:3000` (backend health: `http://localhost:8080/actuator/health`).

### 3. Run Locally (Development / Zero-Dependency Demo Mode)

**Backend (H2 MySQL-compatibility fallback or local MySQL):**
```powershell
cd backend
$env:SPRING_PROFILES_ACTIVE = "embedded"
$env:SERVER_PORT = "8085"
$env:DEMO_USER_PASSWORD = "YourLocalDemoPassword#2026"
mvn spring-boot:run
```

**Frontend (Vite Dev Server):**
```powershell
cd frontend
npm install
$env:VITE_PROXY_TARGET = "http://localhost:8085"
npm run dev
```

Open `http://localhost:5173`.

---

## Hackathon Demo Accounts & Scenario (`DemoDataSeeder`)

When `MEDIFLOW_DEMO_ENABLED=true` and `DEMO_USER_PASSWORD` is configured, startup idempotently seeds:
- **3 Demo Hospitals:** `City General Hospital` (`HOSP-DEL-01`, acute shortage node), `Metro Care Hub` (`HOSP-DEL-02`, donor surplus + near-expiry batch), `Sunrise District Hospital` (`HOSP-DEL-03`, cold-chain surplus + expired/low alert node).
- **105 Days of Synthetic Consumption (`526` daily records):** Feeds `WMA_7_28_V1` demand forecasts and walk-forward `MAE`/`MAPE` evaluation.
- **Pre-Seeded Transfers:** One completed (`RECEIVED`) transfer (`TRF-2026-00001`, tracking code `MFT-DEMO-7K9P-4X2R`) plus one pending (`REQUESTED`) transfer (`TRF-2026-00002`) alongside active `SUGGESTED` redistribution matches.

| Role | Email | Hospital Scope |
| :--- | :--- | :--- |
| `NETWORK_ADMIN` | `coordinator@mediflow.ai` | All 3 hospitals + catalog CRUD |
| `HOSPITAL_ADMIN` | `admin@citygeneral.med` / `admin@metrocare.med` / `admin@sunrisedistrict.med` | Hospital approvals, inventory, analytics |
| `PHARMACIST` | `pharmacy@citygeneral.med` / `pharmacy@metrocare.med` / `pharmacy@sunrisedistrict.med` | Stock operations, consumption, dispatch & QR receipt |
| `ANALYST` | `analyst@citygeneral.med` | Hospital-scoped read-only analytics |

---

## Verification & Documentation Index

- **Setup & Deployment Runbook:** [`docs/setup.md`](docs/setup.md)
- **Live Hackathon Demo Script:** [`docs/DEMO_SCRIPT.md`](docs/DEMO_SCRIPT.md)
- **Testing Report:** [`docs/TESTING_REPORT.md`](docs/TESTING_REPORT.md)
- **Architecture Specification:** [`ARCHITECTURE.md`](ARCHITECTURE.md)
- **Database Schema & Flyway Spec:** [`DATABASE_SCHEMA.md`](DATABASE_SCHEMA.md)
- **REST API Reference:** [`API_CONTRACT.md`](API_CONTRACT.md)
- **Product Requirements & Strategy:** [`PRODUCT_REQUIREMENTS.md`](PRODUCT_REQUIREMENTS.md), [`TESTING_STRATEGY.md`](TESTING_STRATEGY.md)
