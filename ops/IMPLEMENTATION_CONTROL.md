# CareFlow AI — Implementation Control Rules

All engineering agents and contributors must strictly adhere to these controls during every phase of development.

---

## 1. Scope & PR Discipline
- **Small PRs**: Exactly one feature per PR. Target PR size limit: max ~400 lines of code (LOC) to prevent hallucinated changes and enable rigorous review.
- **Inspect Before Codegen**: Always inspect repository files before generating code. Never assume or invent package names, schemas, or existing entities.
- **Phase Gates & Checkpoints**: No phase may proceed until its human-review checkpoint has been satisfied and `repo-questions.md` items are reviewed.

---

## 2. Database & Data Integrity
- **Postgres is Source of Truth**: PostgreSQL holds the authoritative state for patients, appointments, slots, notification jobs, consents, and import jobs.
- **Outbox Pattern (Non-Negotiable)**: Entity state changes and corresponding `outbox_events` must be written in the **exact same SQL transaction**.
- **Neo4j is Read-Only Projection**: Neo4j projects relationships, graph intelligence, and the Git Ship Done graph. Never update Neo4j inside a SQL transaction. Never allow graph reconciliation to alter PostgreSQL data.
- **DB Migrations Require Human Approval**: All Flyway/Liquibase migration SQL scripts must be submitted for explicit human review before merge.

---

## 3. Communication & Outbound Safety
- **Mandatory Outbound Guardrails**: Every outbound message or call must verify:
  1. Tenant isolation & scope
  2. Patient consent & explicit opt-out status
  3. Quiet hours window (e.g., 20:00 – 08:00 clinic local time)
  4. Appointment lifecycle status (no reminders for cancelled/completed visits)
  5. Provider health & circuit breaker state
- **Kill Switches**: Every phase introducing outbound communications must implement and test both global and tenant-level automation kill switches.
- **Idempotency & Deduplication**: All provider calls and webhook handlers must use idempotency keys and enforce unique `provider_event_id` constraints.

---

## 4. AI Agents & Security
- **Typed Tools Only**: LLM agents must interact with the system strictly through typed, server-side validated tools. Raw SQL or direct database/graph access by agents is strictly prohibited.
- **Audit Decision Metadata**: Every agent action must record audit metadata:
  ```json
  {
    "agent": "string",
    "prompt_version": "string",
    "inputs": {},
    "selected_action": "string",
    "confidence": 0.0,
    "timestamp": "ISO-8601",
    "tool_used": "string",
    "outcome": "string",
    "reason": "string"
  }
  ```
- **Prompt Versioning & Human Sign-Off**: Prompts must be versioned. No prompt may be activated in production without human approval.
- **Secrets Management**: No API keys, credentials, or service role secrets in code or repository files. All secrets are injected via environment variables.

---

## 5. MCP Integration & Privacy
- **Supabase MCP**: Service role key must remain server-side only. Short-lived signed URLs for storage. Frontend uses anon key only.
- **Lovable MCP**: Component library or opt-in feedback SDK only. Patient identifiers in feedback must be marked as PII with restricted access.
- **Tenant Toggles**: Each MCP integration must be gated by tenant configuration flags (`useSupabase`, `useLovable`). Default = OFF.

---

## 6. Graph Reconciliation & Provenance
- **Relationship Provenance**: Every projected edge in Neo4j must carry:
  `{source: string, source_id: string, recorded_at: timestamp, confidence: float}`
- **Drift Classification**:
  - `SAFE_TO_REPAIR`: Missing projected node/edge -> auto-heal projection allowed.
  - `REQUIRES_REVIEW`: State discrepancy between Postgres and Neo4j -> create `ReconciliationWarning` in Neo4j and alert admin. Never overwrite Postgres.
