# Phase 2: Auth & Tenant Skeleton — Questions & Ambiguities

**Epic**: Multi-Tenant Isolation & Domain Core  
**Branch**: `feature/phase-2-auth-tenant`  
**Status**: Resolved / Self-Contained

---

### Question 1: How should unauthenticated requests be handled in Phase 2?
- **Decision**: Public endpoints (`/health/*`, `/api/v1/auth/login`, `/api/v1/appointments/import/preview`) do not require authentication. All tenant-scoped domain endpoints (`/api/v1/clinics`, `/api/v1/doctors`, etc.) require an active `X-Tenant-ID` header or valid JWT claim.

---

### Question 2: Should entities mutate existing DB tables in Phase 2?
- **Decision**: Per Phase 2 specifications: "Create entity POJOs without DB migration (annotated but migrations deferred). Human-review checkpoint before applying DB migrations in next phases." Entities are mapped for JPA and verified via in-memory embedded database testing without production table alterations.

---

### Question 3: How is tenant isolation enforced in repositories?
- **Decision**: All repository queries must be explicitly scoped by `tenantId` (e.g., `findAllByTenantId`, `findByIdAndTenantId`). The service layer validates that the entity's `tenantId` matches `TenantContext.getTenantId()`.
