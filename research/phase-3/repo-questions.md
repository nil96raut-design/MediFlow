# Phase 3 - Open Questions & Technical Debt

- Do we eventually want a dedicated `tenants` table to centralize tenant-level configurations (e.g. billing, global preferences), rather than implicitly using `tenant_id` purely as a partition key across entities like `clinics` and `branches`?
- H2 embedded testing doesn't cleanly simulate the `uuid-ossp` extension default generation. For now, Hibernate handles UUID generation, which satisfies both databases. Is there any strict requirement to generate UUIDs exclusively at the database level?
