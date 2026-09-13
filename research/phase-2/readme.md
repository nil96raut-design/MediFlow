# Phase 2: Authentication, Tenant Skeleton & Base Entities — Research

**Epic**: Multi-Tenant Isolation & Domain Core  
**Branch**: `feature/phase-2-auth-tenant`  
**Author**: CareFlow AI Engineering Agent (Antigravity)

---

## 1. Objectives

Phase 2 establishes strict multi-tenant boundary enforcement and creates base domain entities (`Clinic`, `Branch`, `Doctor`, `Patient`, `Appointment`). The architecture ensures that cross-tenant data leakage is physically prevented at the service, repository, and web filter layers.

---

## 2. Multi-Tenancy Design

### 2.1 Discriminator Column Approach
- Every tenant-scoped entity inherits from `BaseTenantEntity`:
  - `tenantId` (UUID, non-null, indexed).
  - `createdAt` (Instant, non-null).
  - `updatedAt` (Instant, non-null).
- `TenantContext` maintains the active tenant ID in a `ThreadLocal<UUID>`, cleared in a `finally` block within `TenantFilter`.

### 2.2 JWT & Authentication Specification
- Roles:
  - `PLATFORM_ADMIN`: Global system administrator.
  - `CLINIC_ADMIN`: Administrator for a specific tenant clinic.
  - `RECEPTIONIST`: Front-desk operator handling scheduling & intake.
  - `DOCTOR`: Healthcare provider viewing schedules & appointments.
  - `STAFF`: General clinic personnel.
  - `PATIENT`: Clinic patient accessing reminders & portal.
- Endpoints:
  - `POST /api/v1/auth/login`: Accepts `{ username, password, tenantId }`, returns `{ token, role, tenantId, expiresAt }`.
  - `GET /api/v1/auth/me`: Returns identity and tenant context for caller.

---

## 3. Base Domain Entities (POJOs)

1. `Clinic`: id, name, code, contactEmail, contactPhone, active.
2. `Branch`: id, tenantId, clinicId, name, branchCode (`MHC`, `WSC`, `DCC`), address.
3. `Doctor`: id, tenantId, name, specialty, active.
4. `Patient`: id, tenantId, firstName, lastName, phone (E.164), email, preferredLanguage.
5. `Appointment`: id, tenantId, patientId, doctorId, branchCode, appointmentTime, status (`SCHEDULED`, `CONFIRMED`, `CANCELLED`, `RESCHEDULE_REQUIRED`).
