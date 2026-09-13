## CareFlow AI — Pull Request Template

### 1. Summary
<!-- Provide a concise 2-3 sentence overview of what this PR introduces and why -->

### 2. Git Ship Done Traceability Links
- **Research Document**: [research/<epic>/readme.md](file:///research/<epic>/readme.md)
- **Critical Questions & Answers**: [research/<epic>/questions.md](file:///research/<epic>/questions.md)
- **Design Specification**: [design/<epic>-spec.md](file:///design/<epic>-spec.md)
- **Analysis & Cost Estimate**: [analysis/<epic>-report.md](file:///analysis/<epic>-report.md)
- **Deterministic Test Dataset**: [tests/<epic>-dataset.json](file:///tests/<epic>-dataset.json)
- **Git Ship Done Graph Node ID**: `<!-- e.g. WorkItem-001 / Design-001 -->`

---

### 3. Tests Added
- [ ] Backend Unit Tests (`mvn test`)
- [ ] Integration Tests (docker-compose / test profile)
- [ ] Deterministic intent / safety test cases
- [ ] Frontend Build & Lint (`npm test && npm run build`)

---

### 4. Danger Checklist
- [ ] **Database Migration**: Does this PR include Flyway/Liquibase migration SQL? (Requires explicit human review)
- [ ] **Outbox Pattern**: Are DB changes and `outbox_events` written in the exact same SQL transaction?
- [ ] **Neo4j Projection**: Does this PR ensure Neo4j is never updated inside a SQL transaction?
- [ ] **Outbound Communications**: Are tenant isolation, patient consent, opt-out, and quiet hours strictly validated?
- [ ] **Kill-Switch**: Is the automated kill-switch tested for this feature?
- [ ] **Provider Cost Impact**: Does this PR increase external SMS, WhatsApp, or Voice telephony costs?
- [ ] **Secrets & PII**: Zero secrets committed; zero PHI exposed in client-facing payloads.

---

### 5. QA Checklist & Rollout Steps
1. Local verification steps (`docker-compose up` or local embedded profile).
2. API endpoint curl commands / Postman collection reference.
3. Health check verification (`/health/*`).
4. Graph reconciliation validation (safe repair vs requires review).
