# Phase 3 - Database Schema Migration & Verification

## Goal
Implement a deterministic database schema migration process using Flyway, replacing Hibernate's auto-DDL generation. Ensure that the schema explicitly enforces referential integrity while remaining compatible with both PostgreSQL (production) and H2 (local testing).

## Key Deliverables
1. **Flyway Integration**: Added `flyway-core` and `flyway-database-postgresql` to the Maven build.
2. **Migration Script (`V1__initial_schema.sql`)**: 
   - Hand-authored standard SQL for tables (`clinics`, `branches`, `doctors`, `patients`, `appointments`).
   - Uses standard `UUID` types to guarantee compatibility between H2 and PostgreSQL without needing explicit Postgres extensions (`uuid-ossp`).
   - Added appropriate foreign keys mapping associations (but intentionally excluded foreign keys on `tenant_id` to `clinics(id)` because `tenant_id` is a logical partition key derived from `BaseTenantEntity`, and our application creates entities with arbitrary `tenantId`s during test setup without necessarily requiring a backing `clinics` row).
3. **Application Configuration**:
   - `spring.jpa.hibernate.ddl-auto` changed from `update` to `validate` in `application-local-embedded.yml`.
   - Spring Boot auto-configuration triggers Flyway to migrate the schema, and Hibernate validates that its entities perfectly match the migrated database structure.
4. **Verification**: 
   - Hibernate schema validation passed.
   - All 30 integration tests completed successfully, confirming the referential integrity logic and context loading.

## Open Questions & Considerations
- `BaseTenantEntity` injects `tenantId` into all entities. For the `Clinic` entity itself, it currently possesses both an `id` and a `tenantId`. In a more complex deployment, we might need a dedicated `tenants` metadata table if `tenantId` requires its own lifecycle outside of the `Clinic`.
- We avoided using `uuid-ossp` default generation at the database layer (e.g., `DEFAULT uuid_generate_v4()`) to keep H2 testing simple. Hibernate is configured to generate the UUIDs at the JPA layer upon persist, which works seamlessly for both SQL dialects.
