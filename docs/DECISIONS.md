# Architecture decision records

## ADR-001 Plain Java 21 backend instead of Spring Boot (Phase 1) - SUPERSEDED by ADR-010 (update 8)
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

## ADR-010 Spring Boot web layer, set up by hand (update 8, ARC-04) - ACCEPTED
- **Context:** ADR-001's exit criterion was met: Maven Central became reachable (through a flaky proxy; every jar's SHA-1 was checked against Central). The owner chose a full rewrite of the routes.
- **Decision:** Spring Boot 4.2.1 (`spring-boot`, `spring-boot-web-server`, `spring-boot-tomcat`), Spring Framework 7.1.1 (MVC) and embedded Tomcat 11.0.30. Every module is a `@Controller`; each of the 347 routes is a `@GetMapping`/`@PostMapping`/`@PutMapping`/`@DeleteMapping` method that takes one `Http.Ctx` and returns a JSON tree, `Http.Text` or `Http.Binary`. **No auto-configuration**: `platform/Http.java` builds the context, Tomcat (virtual threads), the DispatcherServlet with only our argument resolver, response writer and error writer, and one filter (static files, the JSON content-type check, logging, metrics). Kept as they were: JDBC + HikariCP, the checksummed migrator, our own auth, sessions, rate limits and audit; jars stay in `backend/libs` with `Build.java` (no Maven/Gradle build file).
- **Why not more of Spring:** Spring Security, Spring Data or auto-configuration would change tested security behaviour across every route for no user-visible gain; they can be adopted one at a time later, each behind the same test suite.
- **Consequences:** the API, status codes, error bodies and headers are unchanged (252 existing backend tests and 48 browser tests pass unchanged; `SpringWebIT` checks the mapped routes equal the contract). About 14 MB more jars. Part C: the web and mobile apps use a client generated from `openapi.json` (`scripts/gen-api-client.mjs`), so their paths are checked at compile time; bodies stay untyped (KI-111). Differences: `Content-Type` is written `application/json;charset=utf-8` (no space; same meaning); paths Tomcat itself refuses (such as `/../`) get a bare 400 page instead of the web app.

## ADR-011 Settings saved in the database override the env files (update 11) - ACCEPTED
The platform admin changes settings on a page instead of editing files. Saved values (table `platform_settings`) are merged over the environment when the server starts; secrets are sealed with `MFA_ENCRYPTION_KEY` and never returned. Start-up essentials (database, encryption key, port, site address, seed and web folders, demo users, version) stay file-only so a bad saved value cannot lock the owner out. The whole merged set is validated before saving; if a saved value still fails at start-up, the server starts on the file's values and reports the problem. AI settings apply at once; others after a restart.

## ADR-012 Chapter notes are generated from hand-written sources and labelled as AI drafts (update 11) - ACCEPTED
Syllabus trees and notes are written in `content/authoring` (one block per chapter) and generated into the seed by `scripts/gen-content.py`, so the three exams share one note per chapter. Notes carry provenance `AI_DRAFT` and the normal "review pending" status: students see them labelled, and they count as unreviewed everywhere (coverage, launch readiness). Topic lists are paraphrased from the official headings rather than copied; every node stays `EXTRACTED_PENDING_REVIEW` until a subject expert signs it off.

