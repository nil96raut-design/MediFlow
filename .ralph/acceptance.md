# Phase 3 Acceptance Criteria

## Requirements
- [x] Initial database schema (`V1__initial_schema.sql`) must be created with UUIDs, correct relationships, and tenant isolation indexes.
- [x] Flyway dependencies must be active in `pom.xml`.
- [x] Spring Boot must use Flyway for schema management (ddl-auto set to validate).
- [ ] Flyway migrations must successfully execute on local H2 memory DB.
- [ ] Flyway migrations must successfully execute on PostgreSQL in the Docker environment.
- [ ] All tests in the backend must continue to pass, proving that the Flyway schema fulfills the exact definitions required by JPA entities.
