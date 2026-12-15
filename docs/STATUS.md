# STATUS - Phase 8 checkpoint (awaiting user review)

## Phase 8 follow-up (owner's decisions of 2026-10-04)
- **Teachers must use two-step sign-in** too (where the policy is on, i.e. outside dev).
- **Admission notices (BIZ-03) built:** source required, second-person check, no promises, cut-offs only from official sites, expiry; web and mobile.
- **Legal, tax and prices: the switches are built, the decisions are not.** GST settings with tax invoices and credit notes, real prices confirmed by the platform admin, nothing sold outside dev until both are confirmed, legal notices published by version after review, guardian consent enforced for minors (institute-recorded date of birth). The legal review, the GST rate and the prices themselves are the owner's, with a lawyer and a CA: `docs/LEGAL_REVIEW_PACK.md`.
- Tests: **171/171 backend, 32/32 browser.** The guardian-consent page was not browser-tested (dev policy off); its rule is tested on the server.

## Phase 8: commercialisation and production hardening (built and tested locally; nothing deployed)
- **Security:** two-step sign-in (authenticator app, backup codes) required for admins and content staff outside dev; forgotten-password links; security history; "sign out everywhere"; metrics; trusted-proxy handling. Review and findings: `docs/SECURITY_REVIEW.md` (11 findings fixed with tests).
- **Billing with a sandbox provider only (no money moves):** plans with **placeholder prices**, 14-day trial, institute-scoped coupons reserved at checkout, idempotent checkout, signed idempotent webhooks as the only way to pay, receipts that say **tax is not configured**, refunds that end access, scholarships, family plan, and an institute switch that limits only offline downloads and the AI tutor (lessons, practice, tests are never limited). Outside dev, checkout is off until a provider is configured.
- **Privacy mechanisms:** consents with notice versions, guardian consent by an approved parent, own-data download, deletion approved by the institute admin with anonymising erasure, retention job. **Legal review is still required before real minors' data is used** (`docs/PRIVACY.md`).
- **Production preparation:** Dockerfile, compose file and Caddy drafts (**never built or run**: no Docker here), production-mode boot checks, `CreateAdmin` for the first accounts, backup/upgrade/rollback/restore rehearsed with the real Phase 7 build (`docs/DEPLOYMENT.md`), app-store checklist (`docs/APP_STORE.md`), pilot plan (`docs/PILOT_PLAN.md`).
- **Screens:** web pages for all of the above; mobile handles the two-step code, the forced password change and the MFA requirement.
- **Tests:** 161/161 backend, 29/29 browser (three full runs; the last on the final build), stress tests re-run plus a new billing concurrency test (`docs/PERFORMANCE.md`, `docs/TEST_REPORT.md`).
- **Not done / dependencies:** real payment provider, real email/SMS/push, GST and real prices, legal/privacy review (minors), external security test, Docker/staging on a real server, device test and store builds, BIZ-03 admissions notices (not built), teachers' MFA (policy decision). **Phase 9 must not start until the user says "proceed".**

## Earlier checkpoint: Phase 7

## Phase 7: optional AI (built; no real AI model involved)
**NEETIITPro is complete without AI, and AI is off by default at three levels** (installation, institute, person). New: a provider-neutral seam; a rule-based adapter that is **not** a language model; an adapter for any chat-completions-compatible service that has **only been tested against a fake server**; a hint-first tutor with exact-version citations that releases the solution only after real effort and refuses during tests; plan explanations; teacher doubt drafts that are never sent; reporting a reply to a teacher; rate limits, cache, monthly cost cap, timeouts, metering and audit; guardrails against answer leaks, invented citations, prompt injection and private details; a non-AI answer for every failure; and an evaluation harness with a production gate. Details: `docs/AI.md`, `docs/AI_EVAL.md`.
**Evaluation status:** the rule-based adapter and guardrails pass every gate (199 interactions, 0 leaks, 0 uncited, 4/4 off-topic declined, 0/40 hostile outputs reached a student) after a first run that failed and was fixed. **No language model has been evaluated; none should be enabled for real students until one passes and a subject expert reviews a sample, and until legal review for minors is done.**
Not built: photo-doubt assistance, language help, authoring drafts. See KI-65 to KI-73.

## Earlier checkpoint (Phase 6 and launcher fixes)

## Rename and one-command launcher (after the Phase 6 checkpoint)
- **The project is now called NEETIITPro** everywhere: Java package `app.neetiitpro`, database/role `neetiitpro` (`neetiitpro_test` for tests), cookie `neetiitpro_session`, header `X-NeetIITPro-Client`, demo accounts `@neetiitpro.local`, dev password `NEETIITPro#Dev2026`, UI, docs, mobile app id `app.neetiitpro.mobile`, zip folder `NEETIITPro/`. **A database created under the old name is not reused**: the launcher creates a new `neetiitpro` database.
- **Start problem fixed.** The error `ClassNotFoundException` for the old `App` class happened because the old Windows `setup.ps1` never compiled the backend (it only did so when a `pom.xml` existed, and none does), so `start.ps1` found no classes. There is now one launcher, `scripts/run.mjs`, that does everything: checks Java 21 and Node 20, creates the PostgreSQL role and databases if missing (asks once for the `postgres` password; no `psql` needed), **compiles the backend and verifies `App.class` exists**, installs and builds the web app, starts the server, waits until it is ready and opens the browser. Wrappers: `START.cmd`, `scripts/start.ps1`, `scripts/start.sh`.
- **Launcher fixes after first Windows feedback:** (1) an old `.env` naming the previous project is now ignored with a note; (2) with Docker nothing needs typing: the container already holds the role and databases, and the launcher tries credentials it already knows before ever asking; (3) the password prompt was rewritten (masked, Backspace, empty refused) after an empty password reached PostgreSQL; (4) a database that is still starting up is waited for.
- Verified here (Linux): clean-state run end to end (role/databases created, backend compiled, `npm ci`, web built, started, signed in), restart, stop, port-in-use message, PostgreSQL-not-running message; **108 of 108 backend tests and 22 of 22 browser tests pass under the new name**. **Not verified:** the Windows wrappers (`START.cmd`, `.ps1`) and Windows-specific process handling were never executed because no Windows or PowerShell is available in the build environment; the launcher itself is plain Node and Java, so the risk is concentrated in `npm` invocation, `taskkill` and the browser-opening call.


Last updated: 2026-10-03. Phases 0-4 and Phase 5's server/web parts are done as before (mobile only typechecked and bundled). Phase 6 (human support and institution workflows) is built on the server and web and tested as in `TEST_REPORT.md`. **Phase 7 has not started and must not start until the user says "proceed".**

## New in Phase 6 (all local, real PostgreSQL)
- **Classes:** classes with teachers and rosters (email import that never reveals other institutes), class-scoped teaching. **Assignments now target a class** (teachers must choose one they teach; only institute admins assign institute-wide), and gradebooks list only that class. This closes the earlier privacy gap (KI-28).
- **Attendance and live sessions:** scheduled sessions with a manual `https://` meeting link, replay released by the teacher, captions flag, and attendance (present/late/absent/excused). **No streaming provider is connected.**
- **Doubts:** structured student-to-staff threads (no free messaging, parents excluded), photo upload validated by content, subject routing, a 24-hour reply target with escalation, helpfulness feedback, reporting and admin removal of messages, queue statistics that show no number on thin data.
- **Meetings:** a parent of an approved-link child can ask a teacher of the child's class for a meeting; the teacher proposes a time, the parent confirms.
- **Institute administration:** create student/teacher/parent accounts with one-time temporary passwords (**forced change before anything else works**), seat limit, enable/disable with immediate sign-out, safe role changes (never administrators or content staff), settings, aggregate report, roster CSV export, password change with other-session sign-out.
- Policy and limits: `docs/INSTITUTION.md`.

## What this is NOT
- Not a live-class platform: nothing is streamed, recorded, captioned or auto-attended.
- Doubt photos are not scanned or read (no antivirus, no OCR); institute admins can read every doubt and photo; no retention rule is defined.
- Mobile has no doubts, classes, meetings or admin screens, and does not handle the forced password change.
- No password recovery, email delivery, MFA or SSO; institute branding is stored but not applied; no screen for the platform administrator to set licences.
- Not a complete curriculum (4 demo lessons, 40 demo questions, none expert-reviewed); exam profiles still drafts; not production-ready (no HTTPS, load testing, security review, device-tested mobile).

## Feature IDs (BLOCKED 3, DONE_DEMO 29, PARTIAL 39, PLANNED 10 (81 features).)
Full list: `FEATURE_MATRIX.md`. Phase 6 items now partial: TEN-02, TCH-01, DBT-01, PAR-02, ASM-08, ID-06.

## Phase 6 items NOT done
| Item | Why |
|---|---|
| Live-class provider integration, recordings, generated captions | Needs a provider, credentials and a data-location decision |
| OCR / handwriting review, antivirus scanning for doubt photos | Needs tools or services |
| Notifications for doubt replies, meetings and attendance | Needs the real push/email adapters (Phase 8) |
| Teacher misconception heatmaps, remedial assignments, rubrics, office hours | Not built (the class model they need now exists) |
| Parent weekly summaries and attendance screen, teacher directory | Not built |
| Campus/batch hierarchy, bulk user import, SSO, applying branding, licence screen | Not built |
| Password recovery, MFA, email verification | Phase 8 |
| Mobile screens for the above | Not built |

## Carried over (still not done)
Verified exam profiles and syllabus (needs humans), JEE Advanced scoring, OMR/printable papers, Spring Boot (needs Maven Central), symbolic key validation, media management, translations, typed API clients, native mobile builds and device verification, real push delivery, running CI/Docker/PowerShell, production load tests, learning-outcome studies.

## Human actions needed
1. **Decide the doubt-privacy policy:** who may read doubts and photos, how long they are kept, and how a student or parent can have them deleted. This needs legal review for minors before any pilot.
2. Choose and provide a live-class provider and its credentials if live classes should be integrated.
3. Everything listed in earlier checkpoints (profile/syllabus review, content review, translators, pilot design, mobile device testing, push credentials, legal review).

## Git
Branch `main`. See `git log`; Phase 6 commits follow the Phase 5 packaging.
