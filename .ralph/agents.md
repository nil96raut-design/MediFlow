# Ralph Loop — Agent Registry & Tooling Constraints

## 1. Agent Identities & Roles
- **Primary Orchestrator**: Antigravity CareFlow AI Engineering Agent.
- **Architectural Constraints**:
  - Principal Software Architect
  - Senior Backend Engineer (Java 21/24, Spring Boot 3.4)
  - Graph Engineer (Neo4j, Cypher)
  - Security & QA Lead

## 2. Tool Invocation Constraints (Non-Negotiable)
- Agents may only invoke typed server-side tools.
- Never execute raw SQL through an LLM.
- Never execute raw Cypher through an LLM.
- All agent invocations must record:
  ```json
  {
    "actor": "string",
    "agent_id": "string",
    "prompt_version": "string",
    "reason": "string",
    "request_id": "string",
    "event_id": "string",
    "timestamp": "ISO-8601",
    "tenant_id": "string"
  }
  ```

## 3. Allowed Server-Side Typed Tools
1. `getPatient(tenantId, patientId)` -> PatientDTO
2. `getAppointment(tenantId, appointmentId)` -> AppointmentDTO
3. `findAvailableSlots(tenantId, doctorId, dateRange)` -> List<SlotDTO>
4. `checkConsent(tenantId, patientId, channel)` -> ConsentStatusDTO
5. `getReminderHistory(tenantId, appointmentId)` -> List<ReminderRecordDTO>
6. `sendWhatsApp(tenantId, toPhone, templateId, variables)` -> SendResultDTO
7. `sendSMS(tenantId, toPhone, text)` -> SendResultDTO
8. `startVoiceCall(tenantId, toPhone, ivrFlowId)` -> CallResultDTO
9. `confirmAppointment(tenantId, appointmentId)` -> AppointmentDTO
10. `rescheduleAppointment(tenantId, appointmentId, slotId)` -> AppointmentDTO
11. `createEscalation(tenantId, appointmentId, reason, level)` -> EscalationDTO
12. `uploadFileToSupabase(fileRef, tenantId)` -> SupabaseFileDTO
13. `submitLovableFeedback(tenantId, patientId, payload)` -> FeedbackResultDTO

## 4. MCP Server Integrations
- **Supabase MCP**: Scoped to file storage, short-lived signed URLs, non-PHI realtime. Service key never exposed to frontend.
- **Lovable MCP**: UI kit component generation and patient feedback SDK with PII redaction and explicit tenant opt-in.
