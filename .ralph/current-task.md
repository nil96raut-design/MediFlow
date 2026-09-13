# Current Task — Ralph Loop

**Task ID**: `TASK-PHASE-2-001`  
**Phase**: Phase 2 — Auth & Tenant Skeleton  
**Objective**:
1. Create `research/phase-2/readme.md` and `research/phase-2/repo-questions.md`.
2. Implement `BaseTenantEntity` with `tenantId` discriminator and audit fields (`createdAt`, `updatedAt`).
3. Implement `TenantContext` (ThreadLocal) and `TenantFilter` extracting tenant from JWT token or `X-Tenant-ID` header.
4. Implement JWT service and Auth controller (`POST /api/v1/auth/login`, `GET /api/v1/auth/me`).
5. Create base domain JPA entities: `Clinic`, `Branch`, `Doctor`, `Patient`, `Appointment` POJOs (annotated, no direct DB table mutation until Phase 3).
6. Create Spring Data JPA repositories with tenant-scoped query methods.
7. Create endpoints: `GET /api/v1/clinics`, `GET /api/v1/doctors`.
8. Write unit & integration tests proving strict **Tenant Isolation**: user from Tenant A can NEVER see Tenant B resources.
9. Execute tests via `mvn test` until all pass.
10. Update `.ralph` persistent state and commit checkpoint.
