# Architecture decision records

## ADR-001 Plain Java 21 backend instead of Spring Boot (Phase 1) - ACCEPTED, revisit in Phase 2
- **Context:** MASTER_SPEC §10 prefers Java 21 + Spring Boot. The build sandbox cannot reach Maven Central or the Gradle plugin portal, so Spring Boot cannot be downloaded or verified there. JDK 21, PostgreSQL 16 and JUnit 5 are available.
- **Decision:** Build Phase 1 as a modular monolith on the JDK (`com.sun.net.httpserver`), JDBC + HikariCP, Jackson, a small checksummed SQL migrator, JUnit 5. Modules and package boundaries mirror the spec so a Spring migration is mechanical.
- **Consequences:** Less framework security/observability for free (we wrote auth, rate limiting, redaction ourselves); `build-offline.sh` replaces Maven. **Exit criteria:** when Maven Central is reachable, add `pom.xml`, port modules to Spring Boot with identical API and test suite, then delete `build-offline.sh`. Owner: Phase 2.

## ADR-002 PostgreSQL only; no Redis, no vector DB, no microservices
Per spec §10. Sessions, rate limits and attempts live in PostgreSQL. Revisit only with measured need.

## ADR-003 Server-held answer keys; learner-visible questions are projections
Question rows hold `answer_key`, `solution`, `hints`. API serializers for running attempts and practice omit them until submit/answer. Covered by `noAnswerKeyLeakageDuringRunningTest`.

## ADR-004 Attempts pin versions and a scheme snapshot; finalisation is atomic and idempotent
`attempt_items` stores `question_version`; `test_attempts.scheme_snapshot` + `scheme_sha256` freeze scoring rules; submit uses a row-version guarded transaction. Regrading (Phase 3) will be a separate audited operation.

## ADR-005 Exam profiles are drafts until a human verifies them
`exam_profiles.status` DRAFT|VERIFIED with `rules_sha256`. Seeder may update DRAFT rows; VERIFIED rows are immutable. Practice test scheme is labelled "NOT an official exam simulation".

## ADR-006 Syllabus node states: VERIFIED (human) > EXTRACTED_PENDING_REVIEW > UNVERIFIED_PARTIAL
Migration V005. Prevents machine extraction from being presented as certified.

## ADR-007 Web session = HttpOnly cookie; mobile = bearer token in SecureStore
Same opaque server-side session table; revocable. No JWT.

## ADR-008 Web UI is dependency-light
React 19 + Vite + KaTeX; hand-rolled history router; no UI kit. Figures render through `<img>` data URLs so SVG scripts never execute.

## ADR-009 Mobile math shows plain text in Phase 1
KaTeX is web-only. Phase 5 decides between a WebView renderer and native math.
