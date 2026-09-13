# Acceptance Criteria — Ralph Loop

## TASK: TASK-STARTUP-001 (Phase 1 Local Infra & Preview Stub)

### Criteria Status:
- [x] `docker-compose.yml` defines PostgreSQL 16, Neo4j 5, Redis 7, and Mock Provider services.
- [x] `.env.example` documents all required keys with zero hardcoded secrets.
- [x] `mock-providers/server.js` starts on port 8089 and responds to `/health` with 200 UP.
- [x] Backend Spring Boot compiles with zero errors under JDK 24 / Maven.
- [x] No bean definition conflicts exist (single authoritative `HealthCheckController`).
- [x] Endpoints `/health/db`, `/health/neo4j`, `/health/outbox`, `/health/mock-providers` return 200 UP in local-embedded profile.
- [x] Preview intake endpoint (`POST /api/v1/appointments/import/preview`) accepts test dataset, normalizes phones, detects duplicate collisions, and performs ZERO database writes.
- [x] Guarded commit endpoint returns HTTP 423 LOCKED in preview mode with clear safety explanation.
- [x] Integration and unit tests pass cleanly with `mvn test` (16/16 tests passing, 0 failures, 0 errors).
- [x] Commit checkpoint created and `.ralph/progress.md` updated.

**Overall Task Status**: `PASS`
