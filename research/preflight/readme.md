# Pre-flight Repository Audit Snapshot

**Phase**: Phase 0 — Pre-flight Audit & Safety Scaffolding  
**Audit Timestamp**: 2026-09-13T11:08:05Z  
**Branch**: `research/preflight`  
**Auditor**: CareFlow AI Engineering Agent (Antigravity)

---

## 1. Executive Summary

This repository audit establishes the empirical baseline for the CareFlow AI project. Prior to running this audit, no codebase files, build scripts, or database migrations were present. 

Establishing this ground truth prevents hallucination of non-existent packages, legacy database tables, or conflicting OpenAPI schemas.

---

## 2. Environment & System Toolchain Snapshot

| Tool | Status / Version | Notes |
| :--- | :--- | :--- |
| **Operating System** | Windows 11 (amd64) | PowerShell 5.1/7+ default shell |
| **Java JDK** | Oracle JDK 24.0.1 (build 24.0.1+9-30) | Java 24 runtime ready |
| **Build Tool (Backend)** | Apache Maven 3.9.16 | Installed at `C:\apache-maven-3.9.16-bin` |
| **Node.js** | v24.13.0 | Node LTS/Current runtime available |
| **npm** | 11.6.2 | Package manager available |
| **Docker CLI** | **Not in PATH** | Docker daemon / CLI missing from Windows PATH |
| **Git** | 2.x | Active branch: `research/preflight` |

---

## 3. Repository Directory Snapshot

Empirical result of `scripts/repo-inspect.ps1`:

```
D:\Project\CareFlow
├── .git/
├── .github/
│   └── pull_request_template.md
├── .gitignore
├── ops/
│   └── IMPLEMENTATION_CONTROL.md
├── research/
│   └── preflight/
│       ├── readme.md
│       └── repo-questions.md
└── scripts/
    ├── repo-inspect.ps1
    └── repo-inspect.sh
```

---

## 4. Component Audits

### 4.1 Build Scripts
- **Backend**: No `pom.xml` or `build.gradle` previously existed. Greenfield Java 24 / Spring Boot 3.4 project will be established under `backend/pom.xml`.
- **Frontend**: No `package.json` previously existed. Greenfield React / TypeScript / Vite application will be established under `frontend/package.json`.

### 4.2 Docker & Containerization
- No `docker-compose.yml` or `Dockerfile` previously existed.
- Host machine currently lacks `docker` in PATH. Docker Compose definitions for PostgreSQL 16, Neo4j 5, Redis 7, and Mock Providers will be authored in Phase 1, complemented with an embedded in-memory Spring profile (`local-embedded` with H2 / mock Neo4j) to allow immediate local execution even when Docker is unavailable.

### 4.3 Database Migrations
- Checked directories:
  - `backend/src/main/resources/db/migration` (Not present)
  - `db/migration` (Not present)
  - `src/main/resources/db/migration` (Not present)
- **Result**: Zero existing migrations. Flyway migrations will be introduced in Phase 3 under `backend/src/main/resources/db/migration/`.

### 4.4 Packages & Entity Discovery
- Scan for `@Entity` annotations across repository: **0 entities discovered**.
- Greenfield package structure to be locked: `com.careflow.*`:
  - `com.careflow.common.*` (BaseTenantEntity, Exceptions, Audit)
  - `com.careflow.auth.*` (Security, TenantContext, JWT)
  - `com.careflow.domain.clinic.*` (Clinic, Branch, Doctor)
  - `com.careflow.domain.patient.*` (Patient, Consent)
  - `com.careflow.domain.appointment.*` (Slot, Appointment)
  - `com.careflow.domain.notification.*` (NotificationJob, Template)
  - `com.careflow.domain.outbox.*` (OutboxEvent)
  - `com.careflow.domain.importer.*` (ImportJob, ImportJobRow)
  - `com.careflow.domain.voice.*` (VoiceCall)
  - `com.careflow.domain.waitlist.*` (WaitlistEntry)
  - `com.careflow.domain.agent.*` (AgentDecision, TypedTools)

---

## 5. Security & Secrets Baseline
- `.env` and `.env.local` are strictly ignored by `.gitignore`.
- Zero secrets or API keys are stored in source control.
- An `.env.example` file template with non-sensitive variable names will be established in Phase 1.
