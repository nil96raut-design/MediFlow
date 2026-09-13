# Current Task — Ralph Loop

**Task ID**: `TASK-STARTUP-001`  
**Phase**: Startup Sequence & Phase 1 Local Infrastructure  
**Objective**: 
1. Re-establish clean local infrastructure files (`docker-compose.yml`, `.env.example`, `README.local.md`, `mock-providers/`).
2. Implement backend health check endpoints (`/health/db`, `/health/neo4j`, `/health/outbox`, `/health/mock-providers`) without conflicting bean names.
3. Verify with targeted unit/integration tests (`mvn test`) until PASS.
4. Deliver minimal Import Preview API stub and frontend page (preview only, ZERO DB writes).
5. Record checkpoint in `.ralph/progress.md` and await human gate before Phase 3 DB migrations.
