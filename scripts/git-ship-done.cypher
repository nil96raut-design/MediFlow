// scripts/git-ship-done.cypher - Git Ship Done Provenance Ledger Seed
// Nodes & Relationships for CareFlow AI Traceability

// 1. WorkItem (Parent Platform Epic)
MERGE (w:WorkItem {id: 'WorkItem-001'})
ON CREATE SET 
    w.title = 'CareFlow AI Core Platform',
    w.author = 'CareFlow AI Team',
    w.status = 'IN_PROGRESS',
    w.created_at = datetime('2026-09-13T11:00:00Z');

// 2. Phase 0 Pre-Flight Audit Nodes
MERGE (r0:Research {id: 'Research-000'})
ON CREATE SET 
    r0.title = 'Pre-Flight Repository Audit & Safety Baseline',
    r0.url = 'research/preflight/readme.md',
    r0.status = 'COMPLETED',
    r0.created_at = datetime('2026-09-13T11:10:00Z');

MERGE (q0:Question {id: 'Question-000'})
ON CREATE SET 
    q0.title = 'Pre-Flight Architecture & Conventions Questions',
    q0.url = 'research/preflight/repo-questions.md',
    q0.status = 'PENDING_HUMAN_REVIEW',
    q0.created_at = datetime('2026-09-13T11:15:00Z');

MERGE (w)-[:HAS_RESEARCH]->(r0);
MERGE (r0)-[:RAISED_QUESTION]->(q0);

// 3. Phase 1 & 5 Import Engine Research & Safety Design Nodes
MERGE (r1:Research {id: 'Research-001'})
ON CREATE SET 
    r1.title = 'Two-Stage CSV Appointment Intake Engine Research',
    r1.url = 'research/import-engine/readme.md',
    r1.status = 'COMPLETED',
    r1.created_at = datetime('2026-09-13T11:20:00Z');

MERGE (d1:Design {id: 'Design-001'})
ON CREATE SET 
    d1.title = 'Two-Stage Import Safety Contract (Zero DB Writes on Preview, Atomic Outbox on Commit)',
    d1.url = 'design/import-engine-spec.md',
    d1.status = 'DRAFTED',
    d1.created_at = datetime('2026-09-13T11:30:00Z');

MERGE (w)-[:HAS_RESEARCH]->(r1);
MERGE (d1)-[:DERIVED_FROM]->(r1);

// 4. TestRun Node (Verification Evidence)
MERGE (t1:TestRun {id: 'TestRun-001'})
ON CREATE SET 
    t1.suite = 'Health Check & Import Preview Test Suite',
    t1.testsRun = 16,
    t1.passed = 16,
    t1.failed = 0,
    t1.status = 'SUCCESS',
    t1.commit_sha = '8815e5e',
    t1.timestamp = datetime('2026-09-13T12:15:00Z');

MERGE (t1)-[:VERIFIES]->(d1);

// 5. Phase 2 Auth & Multi-Tenant Isolation Nodes
MERGE (r2:Research {id: 'Research-002'})
ON CREATE SET 
    r2.title = 'Multi-Tenant Isolation & HMAC-SHA256 JWT Authentication Architecture',
    r2.url = 'research/phase-2/readme.md',
    r2.status = 'COMPLETED',
    r2.created_at = datetime('2026-09-13T14:00:00Z');

MERGE (q2:Question {id: 'Question-002'})
ON CREATE SET 
    q2.title = 'Phase 2 Architecture Questions: Tenant Context Propagation & Edge Cases',
    q2.url = 'research/phase-2/repo-questions.md',
    q2.status = 'RESOLVED',
    q2.created_at = datetime('2026-09-13T14:05:00Z');

MERGE (d2:Design {id: 'Design-002'})
ON CREATE SET 
    d2.title = 'BaseTenantEntity, ThreadLocal TenantContext, and Repository Scoping Design',
    d2.url = 'research/phase-2/readme.md',
    d2.status = 'IMPLEMENTED',
    d2.created_at = datetime('2026-09-13T14:10:00Z');

MERGE (t2:TestRun {id: 'TestRun-002'})
ON CREATE SET 
    t2.suite = 'Multi-Tenant Isolation & JWT Auth Suite',
    t2.testsRun = 30,
    t2.passed = 30,
    t2.failed = 0,
    t2.status = 'SUCCESS',
    t2.commit_sha = '59d7ac1',
    t2.timestamp = datetime('2026-09-13T14:15:00Z');

MERGE (w)-[:HAS_RESEARCH]->(r2);
MERGE (r2)-[:RAISED_QUESTION]->(q2);
MERGE (d2)-[:DERIVED_FROM]->(r2);
MERGE (t2)-[:VERIFIES]->(d2);

