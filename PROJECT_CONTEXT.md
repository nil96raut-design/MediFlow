# MediFlow AI — Project Context

> **Problem Statement**: P5 — Smart healthcare logistics platform for real-time drug inventory and distribution management  
> **Development Environment**: Google Antigravity  
> **Development Model**: Solo developer using AI-assisted coding  
> **Status**: Phase 0 — Documentation & Architecture Baseline

---

## 1. Executive Summary

**MediFlow AI** is an **Intelligent Healthcare Supply Chain and Medicine Redistribution Platform** built as a national-level hackathon solution for **Problem Statement P5**. It empowers hospital networks to monitor batch-wise medicine stock in real time, track daily consumption, forecast short-term demand, detect impending stockouts or expiry risks early, generate safe medicine redistribution recommendations across hospitals, and execute human-approved, QR-verified stock transfers with a full audit ledger.

---

## 2. Problem & Solution Overview

### 2.1 Core Challenges Addressed
1. **Unbalanced Hospital Stock**: One hospital faces critical medicine stockouts while a neighboring hospital holds surplus inventory approaching expiration.
2. **Lack of Batch & Expiry Visibility**: Aggregate stock counts hide expired or near-expiry batches and violate FEFO (First-Expired, First-Out) dispensing.
3. **Blind Consumption & Reactive Ordering**: Without daily consumption tracking and short-term forecasting, pharmacies discover shortages only after shelves are empty.
4. **Unsafe & Unaudited Transfers**: Ad-hoc manual transfers risk violating donor safety stock, losing chain-of-custody, or processing duplicate dispatches/receipts.

### 2.2 MediFlow AI Solution
MediFlow AI provides a single **modular monolith** platform coordinating:
- **Real-Time Batch Inventory & Immutable Stock Ledger**
- **Daily Consumption Tracking & Short-Horizon Demand Forecasting**
- **Automated Shortage & Expiry-Risk Detection**
- **Smart Safety-Preserving Redistribution Recommendations**
- **Authorized Human Approval, QR-Verified Dispatch/Receipt & Analytics**

---

## 3. Technology Stack (Authoritative Baseline)

| Layer | Technology | Purpose |
| :--- | :--- | :--- |
| **Backend Runtime** | Java 21 (LTS) | Modern strongly typed backend runtime |
| **Backend Framework** | Spring Boot 3.5.x | Modular monolith REST API & all business logic |
| **Build Tool** | Maven | Dependency management, test execution, packaging |
| **Security** | Spring Security (JWT + RBAC) | Stateless auth, role authorization, hospital isolation |
| **Persistence & ORM** | Spring Data JPA + Hibernate | Transactional repositories, pessimistic/optimistic locking |
| **Database & Migrations** | MySQL 8 + Flyway | Relational ACID store with deterministic versioned DDL |
| **Frontend** | React + TypeScript + Vite | Fast responsive SPA for hospital & network operations |
| **Styling & Charts** | Tailwind CSS + Recharts | Clean clinical logistics UI and analytics visualizations |
| **Local Infrastructure** | Docker Compose | Reproducible MySQL 8 and full-stack container orchestration |

---

## 4. Core Modules (12 Modules)

1. **Authentication and Role Management** (`auth`)
2. **Hospital Management** (`hospital`)
3. **Medicine Catalog** (`catalog`)
4. **Batch-Wise Inventory** (`inventory`)
5. **Inventory Movement Ledger** (`ledger`)
6. **Daily Consumption Tracking** (`consumption`)
7. **Demand Forecasting** (`forecasting`)
8. **Shortage Detection** (`shortage`)
9. **Smart Redistribution Recommendations** (`redistribution`)
10. **Transfer Approval and Tracking** (`transfer`)
11. **QR-Based Transfer Verification** (`qr`)
12. **Alerts and Analytics** (`analytics`)

---

## 5. Non-Negotiable Business Rules

Every implementation phase must enforce these 11 invariants in Spring Boot domain services and MySQL constraints:

1. **Never allow negative inventory** (`quantity_on_hand >= 0` enforced transactionally and via DB check constraints).
2. **Never transfer expired batches** (exclude `expiry_date <= CURRENT_DATE` at recommendation, approval, dispatch, and receipt).
3. **Preserve donor hospital safety stock** (transferable surplus = usable non-expired stock minus configured `safety_stock_qty`).
4. **Match medicines by exact medicine identity** (strict matching on `medicine_id` / canonical medicine identity; never fuzzy substitution).
5. **Do not modify inventory when a recommendation is generated** (recommendations are non-mutating proposals).
6. **Reduce donor inventory only at dispatch** (approval reserves/authorizes workflow only; deduction occurs atomically at dispatch).
7. **Increase receiver inventory only at receipt** (receiver stock increases only upon verified QR receipt completion).
8. **Record every stock movement** (every batch quantity change writes an immutable `inventory_movements` ledger row in the same SQL transaction).
9. **Prevent duplicate transfer processing** (optimistic locking, strict state machine transitions, idempotency keys, single-use QR verification).
10. **Enforce hospital-level data isolation** (hospital users only access/mutate data for their JWT-bound `hospital_id`).
11. **Require authorized human approval** (no automatic transfer dispatch; authorized human approval is mandatory).

---

## 6. Vibe-Coding Governance Rules

1. Inspect the existing codebase before modifications.
2. Read the project documentation before each task.
3. Plan the implementation before coding.
4. Implement one phase at a time.
5. Do not rewrite unrelated working modules.
6. Use DTOs and proper validation.
7. Use transactions for inventory operations.
8. Create automated tests for business rules.
9. Run the application and relevant tests.
10. Fix build errors before declaring completion.
11. Never claim a test passed unless it was executed.
12. Report modified files, test results, and remaining issues.

---

## 7. Planned Workspace Structure

Only the 7 root documentation files exist at Phase 0. Implementation directories will be created incrementally per [DEVELOPMENT_ROADMAP.md](./DEVELOPMENT_ROADMAP.md):

```text
MediFlow/
├── PROJECT_CONTEXT.md          # Vision, stack, 12 modules, 11 business rules, governance
├── PRODUCT_REQUIREMENTS.md     # Roles, functional requirements, workflows, NFRs
├── ARCHITECTURE.md             # Modular monolith design, Spring Boot & React structure
├── DATABASE_SCHEMA.md          # MySQL 8 ERD, Flyway DDL specs, constraints, indexes
├── API_CONTRACT.md             # REST /api/v1 endpoints, DTOs, error codes, security rules
├── TESTING_STRATEGY.md         # Business-rule tests, concurrency/isolation verification
├── DEVELOPMENT_ROADMAP.md      # Incremental phase plan with demo checkpoints
├── backend/                    # (Planned) Java 21 / Spring Boot 3.5.x Maven application
├── frontend/                   # (Planned) React + TypeScript + Vite + Tailwind + Recharts
├── infra/                      # (Planned) Docker Compose & local/demo environment scripts
└── docs/                       # (Planned) Architecture notes, demo script, runbooks
```

---

## 8. Repository Note (Phase 0 Baseline)

- The local `.git` metadata currently retains commits from an unrelated earlier workspace (`CareFlow`). Do not restore or mix those files into MediFlow AI; treat `backend/`, `frontend/`, `infra/`, and `docs/` as clean greenfield modules starting in Phase 1.

---

## 9. Documentation Index

- [PRODUCT_REQUIREMENTS.md](./PRODUCT_REQUIREMENTS.md) — Personas, 12-module functional specification, state machines, NFRs.
- [ARCHITECTURE.md](./ARCHITECTURE.md) — Modular monolith package architecture, transactional patterns, security, React architecture.
- [DATABASE_SCHEMA.md](./DATABASE_SCHEMA.md) — MySQL 8 schema, Flyway table specs, constraints, and ledger model.
- [API_CONTRACT.md](./API_CONTRACT.md) — REST endpoints, DTO validation contracts, status codes, QR & transfer flows.
- [TESTING_STRATEGY.md](./TESTING_STRATEGY.md) — Automated verification of all 11 business rules, API integration, and UI checks.
- [DEVELOPMENT_ROADMAP.md](./DEVELOPMENT_ROADMAP.md) — Incremental phase-by-phase build plan optimized for hackathon demonstration stability.
