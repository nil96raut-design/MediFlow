# Architectural Decisions Ledger — Ralph Loop

| Decision ID | Date | Subject | Context & Rationale | Status |
| :--- | :--- | :--- | :--- | :--- |
| `DEC-001` | 2026-09-13 | Outbox Pattern as Mandatory Standard | To prevent dual-write corruption between PostgreSQL and Neo4j, all domain updates and `outbox_events` must share the same SQL transaction. | **ACCEPTED** |
| `DEC-002` | 2026-09-13 | Neo4j Read-Only Projection | Neo4j must never serve as the transactional source of truth; all graph mutations are driven by outbox subscribers. | **ACCEPTED** |
| `DEC-003` | 2026-09-13 | Dual-Mode Local Infrastructure | Provide standard `docker-compose.yml` for containerized environments and `application-local-embedded.yml` for developer workstations without local Docker daemon. | **ACCEPTED** |
| `DEC-004` | 2026-09-13 | Port Allocations | Postgres: 5432, Neo4j: 7474/7687, Redis: 6379, MockProvider: 8089, Backend: 8080. Port 8089 selected for mock provider to avoid collision with 8081. | **ACCEPTED** |
| `DEC-005` | 2026-09-13 | Two-Stage Import Safety Contract | Stage 1 (Preview) guarantees ZERO database writes. Stage 2 (Commit) executes inside an atomic transaction with outbox publishing. | **ACCEPTED** |
