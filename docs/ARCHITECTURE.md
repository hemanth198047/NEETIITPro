# Architecture (Phase 1)

```
Browser (React 19 + TS + Vite)          Mobile (Expo / React Native)
          \  HttpOnly cookie                 /  Bearer token (SecureStore)
           v                                 v
        NEETIITPro backend  (Java 21, one process, Spring Boot 4 + Spring MVC on embedded Tomcat, JSON API /api/v1 + serves frontend/web/dist)
   +-----------+-----------+----------+----------+------------+----------+
   | identity  | curriculum| content  | practice | assessment | progress |
   +-----------+-----------+----------+----------+------------+----------+
   | platform: http, db (HikariCP/JDBC), config, json, migrator, structured redacted logs | seed loader |
        |
        v
   PostgreSQL 16 (only datastore)
```

- **Modular monolith** per MASTER_SPEC §10: modules in `backend/src/main/java/app/neetiitpro/<module>`; modules talk through their own tables plus shared `platform` helpers. Further spec modules (media, planning, doubts, classrooms, notifications, billing, AI adapters, reporting) are planned and have no code yet.
- **No-AI mode:** nothing calls an AI provider; `/system` reports `aiMode: NO_AI`.
- **Request path:** authentication resolves the bearer/cookie session, roles are checked per route, then tenant and ownership are checked per object (attempts are owner-only; content visibility depends on tenant demo flag and publish state).
- **Assessment path:** start (idempotent, resumable) → autosave (sequence-ordered) → submit (atomic, idempotent) or expiry sweeper auto-submit at the server deadline → scoring engine (exact decimal, scheme snapshot) → result stored → remediation computed from the pinned result.
- **Content path:** author drafts → reviewer approves → approver publishes; versions immutable; demo-flagged content is hidden from tenants without the demo flag.
- **Deployment:** none yet. Local: `scripts/start.sh`. Staging/production, backups, observability and rollback runbooks are Phase 8.
- **Decisions:** `docs/DECISIONS.md`.
