# Blockers Ledger — Ralph Loop

| Blocker ID | Description | Cause | Evidence | Resolution / Status |
| :--- | :--- | :--- | :--- | :--- |
| `BLK-001` | Conflicting Bean Definition in HealthCheckController | Two classes named `HealthCheckController` were created in `com.careflow.health` and `com.careflow.controller`. | `ConflictingBeanDefinitionException` during `mvn test` surefire run. | Consolidate into a single authoritative controller under `com.careflow.health.HealthCheckController`. **[IN PROGRESS]** |
| `BLK-002` | Docker CLI missing on Windows host | Docker CLI is not in host system's PATH. | `docker : The term 'docker' is not recognized` | Provide `docker-compose.yml` for CI & Docker environments, plus `application-local-embedded.yml` for zero-friction local developer execution. **[RESOLVED]** |
