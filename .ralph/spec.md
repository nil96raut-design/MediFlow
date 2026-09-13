# Ralph Loop Specification — CareFlow AI

**Project**: CareFlow AI  
**Mission**: Implement a local-first, production-ready clinic appointment and patient communication platform, runnable reliably with `docker-compose` and architected for GCP deployment.  
**Version**: 1.0.0  
**Repository**: `D:/Project/CareFlow`  
**Execution Model**: Ralph Loop (Test-driven, atomic, verified, adversarial check before commit).

---

## 1. Architectural Guardrails (Non-Negotiable)

1. **Postgres is Source of Truth**: Patients, appointments, consents, slots, notification jobs, and outbox events live authoritatively in PostgreSQL.
2. **Outbox Pattern**: Domain entity write + `outbox_events` record occur in the **exact same SQL transaction**.
3. **Neo4j is Read-Only Projection**: Neo4j projects relationship intelligence, communication context, and the Git Ship Done provenance graph. Never update Neo4j inside a SQL transaction. Never allow graph reconciliation to alter PostgreSQL data.
4. **Typed Agent Tools Only**: Agents (LLMs) operate strictly via server-side typed tools. Direct SQL or Cypher execution by agents is prohibited.
5. **Mandatory Outbound Guardrails**: Every communication must verify: tenant scope, patient consent, opt-out, quiet hours, appointment status, and provider health.
6. **Kill Switches**: Global and tenant-level automation kill switches must be present and tested.
7. **MCP Boundaries**: Supabase (file storage/signed URLs) and Lovable (UI components/opt-in feedback) are optional, tenant-toggleable, and service role keys are never sent to frontend.

---

## 2. Phase Matrix & Roadmap

| Phase | Description | Key Deliverables | Human Gate |
| :--- | :--- | :--- | :--- |
| **Phase 0** | Preflight Audit & Safety | `research/preflight/*`, `ops/IMPLEMENTATION_CONTROL.md`, `.ralph/*` | Human review of `repo-questions.md` |
| **Phase 1** | Local Infra & Mocks | `docker-compose.yml`, `.env.example`, `mock-providers/`, `/health/*` endpoints | Verify containers + health check pass |
| **Phase 2** | Auth & Tenant Skeleton | JWT auth, `BaseTenantEntity`, Clinic, Branch, Doctor, Patient, Appointment POJOs | Entity mapping review |
| **Phase 3** | Outbox & Notification Jobs | Flyway migration, JPA entities, transactional producer test | **Explicit human approval of SQL migration** |
| **Phase 4** | Appointment Engine | `SlotService`, `AppointmentService`, slot algorithm, concurrent booking tests | Test pass verification |
| **Phase 5** | CSV Import Engine | `ImportJob`, 2-stage intake (preview = 0 DB writes; commit = transactional outbox) | Error handling & rollback review |
| **Phase 6** | Notification Workers | Scheduler worker, `FOR UPDATE SKIP LOCKED`, provider routing, quiet hours | Fallback policy review |
| **Phase 7** | Webhooks & Idempotency | Secured webhooks, unique `provider_event_id` dedup, delivery receipts | Signature verification approval |
| **Phase 8** | Neo4j Projection | `GraphProjectionService`, outbox subscriber, Cypher queries, reconciliation | **Human approval of auto-repair policy** |
| **Phase 9** | Conversation & Takeover | `Conversation`, `Message`, receptionist takeover APIs, frontend inbox | UX acceptance & safety review |
| **Phase 10** | Multilingual Voice IVR | `VoiceCall`, DTMF menu (1-confirm, 2-reschedule, 3-cancel, 0-human), TTS/STT | Telephony scripts review |
| **Phase 11** | Waitlist & Doctor Absence | `WaitlistEntry`, `WaitlistService`, `DoctorAbsenceService` (flags `RESCHEDULE_REQUIRED`) | Reschedule policy review |
| **Phase 12** | Agent Tooling & Safety | Typed server-side tools, `agent_decisions` audit, prompt versioning | **Human sign-off on prompts** |
| **Phase 13** | MCP Integrations | Supabase signed URLs, Lovable feedback with opt-in, tenant toggles | **Approval of secrets & quotas** |
| **Phase 14** | ROI Analytics & Metering | `ROIAnalyticsService`, usage meters, ROI page & PDF export | Financial assumptions review |
| **Phase 15** | Git Ship Done Graph CI/CD | GitHub Actions, Neo4j Ship Done schema, PR/Ship/TestRun nodes | Workflow permissions approval |
| **Phase 16** | Production Hardening | Security scans, automated backups runbook, structured logs, metrics | **Security sign-off** |
| **Phase 17** | Pilot Rollout & Postmortem | Clinic onboarding checklist, 2-4 week pilot metrics, postmortem backlog | Pilot acceptance sign-off |
