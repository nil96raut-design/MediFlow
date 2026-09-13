# Acceptance Criteria — Ralph Loop

## TASK: TASK-PHASE-2-001 (Phase 2 Auth & Tenant Skeleton)

### Acceptance Criteria:
- [x] `research/phase-2/readme.md` and `research/phase-2/repo-questions.md` present.
- [x] `BaseTenantEntity` base class provides `tenantId` (UUID) with audit timestamps.
- [x] `TenantContext` provides thread-safe tenant storage with cleanup.
- [x] `TenantFilter` intercepts requests and enforces `X-Tenant-ID` or JWT claims.
- [x] Auth endpoints implemented: `POST /api/v1/auth/login` returns signed token; `GET /api/v1/auth/me` returns current user & tenant.
- [x] JPA entities defined: `Clinic`, `Branch`, `Doctor`, `Patient`, `Appointment` POJOs with validation constraints.
- [x] Role skeleton defined (`PLATFORM_ADMIN`, `CLINIC_ADMIN`, `RECEPTIONIST`, `DOCTOR`, `STAFF`, `PATIENT`).
- [x] Repositories provide tenant-scoped queries: `findAllByTenantId(...)`.
- [x] Endpoints `GET /api/v1/clinics` and `GET /api/v1/doctors` return only resources for caller's tenant.
- [x] Integration test verifies **Tenant Isolation**: request with Tenant A cannot see Tenant B clinics, doctors, or appointments.
- [x] All tests pass via `mvn test` with zero regressions (30/30 tests pass).
