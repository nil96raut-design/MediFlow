# Pre-flight Critical Repository Questions & Ambiguities

**Phase**: Phase 0 — Pre-flight Audit & Safety Scaffolding  
**Branch**: `research/preflight`  
**Checkpoint**: Human Review Required before proceeding to Phase 1.

---

The following architectural and convention questions were identified during the pre-flight inspection of the greenfield repository. Please review and provide explicit confirmation.

---

### Question 1: Package Namespace & Maven Coordinates
- **Finding**: No existing Java packages or `pom.xml` were found.
- **Proposed Convention**:
  - Root package: `com.careflow`
  - Maven groupId: `com.careflow`
  - Maven artifactId: `careflow-backend`
  - Java version: Java 21/24 (Compatible with installed JDK 24)
- **Reviewer Action**: Confirm or provide alternative namespace.
- **Status**: [PENDING HUMAN REVIEW]

---

### Question 2: Local Runtime & Docker Absence on Host
- **Finding**: The `docker` CLI is currently not present in the host system's `PATH` (`docker : The term 'docker' is not recognized`).
- **Proposed Strategy**:
  - We will provide a full, production-grade `docker-compose.yml` defining PostgreSQL 16, Neo4j 5, Redis 7, and Mock Communication Providers (for CI and Docker-enabled hosts).
  - In addition, we will configure an active local profile (`application-local.yml`) with in-memory/embedded fallbacks (H2 PostgreSQL-compatibility mode, mock Neo4j projection driver, in-memory mock Redis) so that `mvn test`, backend startup, and development work can run locally on this machine without blockers.
- **Reviewer Action**: Confirm this dual-mode local infrastructure strategy.
- **Status**: [PENDING HUMAN REVIEW]

---

### Question 3: Primary Git Branch Name & Branch Protections
- **Finding**: The local Git repository currently defaults to `master` with zero commits.
- **Proposed Convention**:
  - Standardize primary branch on `main` (or retain `master` if preferred).
  - Follow the branching policy:
    - `research/<epic>-<short>`
    - `design/<epic>-v1`
    - `feature/<epic>/<short-desc>`
    - `hotfix/<issue>`
  - Enforce PR reviews before merge.
- **Reviewer Action**: Confirm whether to rename default branch to `main` and lock branching rules.
- **Status**: [PENDING HUMAN REVIEW]

---

### Question 4: Git Ship Done Node ID Sequence & Storage
- **Finding**: Greenfield state. No previous Git Ship Done Graph nodes exist in Neo4j.
- **Proposed Convention**:
  - Start node ID sequence from `001`:
    - `WorkItem-001` (Core CareFlow Platform)
    - `Research-000` (Pre-flight Audit)
    - `Research-001` (Import Engine Research)
    - `Design-001` (Import Engine & Core Specs)
  - Nodes will be initialized via Cypher script `scripts/git-ship-done.cypher` and updated via outbox/webhook integration.
- **Reviewer Action**: Confirm node naming scheme.
- **Status**: [PENDING HUMAN REVIEW]

---

### Question 5: API Prefix & Health Check Routing
- **Finding**: No existing routing or OpenAPI paths exist.
- **Proposed Convention**:
  - Domain API endpoints: `/api/v1/*` (e.g. `/api/v1/appointments`, `/api/v1/clinics`, `/api/v1/tools/*`).
  - Health check endpoints:
    - `/health/db`
    - `/health/neo4j`
    - `/health/outbox`
    - `/health/mock-providers`
    - Spring Boot Actuator: `/actuator/health`
- **Reviewer Action**: Confirm routing conventions.
- **Status**: [PENDING HUMAN REVIEW]

---

### Question 6: Tenant Isolation Mechanism
- **Finding**: Base entity architecture needs explicit scoping.
- **Proposed Convention**:
  - Base class: `BaseTenantEntity` containing `tenant_id` (UUID).
  - Web filter extracts tenant from JWT token / `X-Tenant-ID` header into `TenantContext` (ThreadLocal).
  - Service and repository layers enforce tenant predicate on every query.
- **Reviewer Action**: Confirm tenant isolation approach.
- **Status**: [PENDING HUMAN REVIEW]
