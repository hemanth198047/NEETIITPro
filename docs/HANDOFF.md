# HANDOFF (read with AGENTS.md)

## Rename and launcher (read first)
The project name is **NEETIITPro** (identifiers `neetiitpro`). Start everything with `node scripts/run.mjs start` (see `docs/RUNBOOK.md` section 3). Windows wrappers are untested here. Databases created under the previous project name are not used; old dumps are not compatible because migration text changed.

## Update 11 in one paragraph
Design tokens (`packages/design-tokens/tokens.json`, `node scripts/gen-tokens.mjs`) carry the brand sheet; `components/Brand.tsx` has the logo, subject badges and the progress ring; `pages/Home.tsx` holds the landing page, sign-in and student dashboard. Settings: table `platform_settings` (V023), `platform/Settings.java` (definitions, sealing, validation), `admin/SettingsModule.java` (routes), `ai/AiCatalog.java` (providers, model lists, default free model), `pages/Settings.tsx`; `App` merges saved settings over the environment at start-up. Content: edit `content/authoring/notes-*.txt` and `exams.txt`, then run `python3 scripts/gen-content.py` (writes the seed syllabi, `notes-*.json` lessons, concepts and `docs/CONTENT_COVERAGE.csv`); bump `| vN` on a note's header when it changes, because published lesson versions are never edited. V024 removed the old partial syllabus nodes. Student page: `pages/Syllabus.tsx`.

## Update 10 in one line
Compose projects are named in the files (`name:`); `adoptOldProject` in run.mjs moves pre-update-10 stacks ("infra", "prod") once. Ports: `portFree`/`findFreePort` in run.mjs; chosen dev ports live in `.run/dev-port` and `.run/dev-db-port`.

## Update 9 (scripts) in one paragraph
Every start, stop and maintenance command goes through `scripts/run.mjs <command> [dev|staging|production]`; the `.cmd`, `.sh` and `.ps1` files only call it. Staging uses `infra/staging/docker-compose.staging.yml`, production `infra/prod/docker-compose.prod.yml`; their settings files are generated on the first start and are git-ignored. Docker Compose gets only the settings file's values (`composeEnv` in run.mjs), never the shell's. Never put a note after an empty setting in an env file (Docker reads it as the value).

## Update 8 (Spring Boot web layer) in one paragraph
`platform/Http.java` now starts Spring Boot's embedded Tomcat and a hand-configured Spring MVC (no auto-configuration, ADR-010). Every module is a `@Controller` and each route a `@GetMapping`/`@PostMapping`/`@PutMapping`/`@DeleteMapping` method `public Object name(Http.Ctx ctx)`; add a new route the same way and register a new module with `http.register(module)` in `App`. Then run `python3 scripts/gen-openapi.py`, `scripts/check-contract.py` and `node scripts/gen-api-client.mjs`; `SpringWebIT` fails if the mappings and `openapi.json` differ, `ApiClientTest` if the apps' client is stale. Resume: `java backend/Build.java test` expects **255/255** on a fresh `neetiitpro_test`; browser suite 48/48.

## Update 6 (Phase 9 recreated + completion work) in one paragraph
Code: `launch/` (LaunchModule, QualityModule), `curriculum/SyllabusModule`, `learner/StudyToolsModule`, `assessment/ScorecardModule`, `classroom/TeachingExtrasModule`, `admin/OpsModule`, `content/ContentToolsModule` + `MathCheck`, `platform/` (`Flags`, `Providers`, `MediaPolicy`, per-route body limits in `Http`), `billing/RazorpayProvider`, `security/SmtpEmailProvider`, `notify/` (`ExpoPushAdapter`, `SmsProvider`, `Outbox`, background `deliverDue`), `privacy/PrivacyModule` (erasure/export cover the new tables), `App.startJobs` (started by `main` only); migrations `V016`-`V019`; English UI strings `content/seed/ui/en.json` (+ identical `frontend/web/src/i18n/en.json`). Web: `pages/` Study, Community, Support, Operations, ContentTools, TeachingExtras, Launch; `components/` kit, StudyBits, Scorecard, Media, AccountExtras, MyClassExtras; `i18n.tsx`. Mobile: `src/study.tsx`, `src/push.ts` (expo-notifications, expo-device, expo-constants added). Tests: QualityIT, LaunchIT, SyllabusIT, StudyToolsIT, ScorecardIT, TeachingExtrasIT, OpsIT, ContentToolsIT, ChannelsIT, ProvidersIT, NotificationDeliveryIT and unit tests (MathCheck, scorecard rules, flashcards, media policy, UI strings); browser `completion-phase10.spec.ts`. Rules: real providers stay off until the owner approves; key policies only on an institute's own tests; parents never see individual answers, notes or scorecards; every new personal-data table must be added to erasure and export.

## Resume checks (update 6)
Start PostgreSQL (`pg_ctlcluster 16 main start` in the sandbox). `java backend/Build.java test` expects **252/252** on a fresh `neetiitpro_test`. With the server started as `AI_ENABLED=true AI_PROVIDER=extractive`, `cd tests/e2e && npx playwright test` expects **48/48**. The remaining code gaps are listed in STATUS under "Coding still open".

## Phase 8 (commerce, security, privacy, production) in one paragraph
Code: `backend/.../security/` (`Totp`, `SecretBox`, `MfaService`, `SecurityModule`, `SecurityPolicy`, email seam with `DevEmailProvider`), `billing/` (`BillingModule`, `Entitlements`, `PaymentProvider`, `SandboxProvider`, `WebhookSigner`), `privacy/PrivacyModule`, `platform/Metrics` and trusted proxies in `platform/Http`, `tools/CreateAdmin`, migration `V014`; web `frontend/web/src/pages/Account.tsx` (recovery, MFA, account and privacy, plans, sandbox checkout, institute billing at `/finance`, platform retention at `/platform`); mobile `App.tsx` (MFA code, forced password change, MFA notice); deployment `infra/prod/`; scripts `stress-billing.py`; tests `AccountSecurityIT`, `BillingIT`, `PrivacyIT`, `ObservabilityIT`, `BootstrapIT`, `TotpTest`, `WebhookSignerTest`, `tests/e2e/specs/commerce-phase8.spec.ts`. Rules: an order becomes paid **only** through a signed webhook; never add a real payment or email adapter without the owner's credentials and approval; never deploy without authorisation; prices are placeholders.

## Where things stand
Phases 0-8 delivered as described in STATUS.md and TEST_REPORT.md (mobile never run on a device; production files never run). Phase 8 follow-up: `notices/NoticesModule`, `billing/Tax` + `CommerceAdmin`, `privacy/LegalModule`, migration `V015`, web `pages/Notices.tsx` and Platform/Billing sections in `pages/Account.tsx`, tests `NoticesIT`, `CommerceSetupIT`, `LegalIT`, `tests/e2e/specs/compliance-phase8.spec.ts`. Resume checks: `java backend/Build.java test` expects **171/171**; with the server started as `AI_ENABLED=true AI_PROVIDER=extractive`, `cd tests/e2e && npx playwright test` expects **32/32**.

## Phase 7 (optional AI) in one paragraph
Code: `backend/.../ai/` (`AiProvider`, `ExtractiveProvider`, `HttpChatProvider`, `Guardrails`, `Retriever`, `AiModule`), migration `V013`, `frontend/web/src/components/Ai.tsx`, tests `AiIT`, `GuardrailsTest`, `AiEvalIT`, `tests/e2e/specs/ai-phase7.spec.ts` (needs the server started with `AI_ENABLED=true AI_PROVIDER=extractive`), dataset `content/ai-eval/cases.json`. Rules: never loosen a gate to make something pass; any change to prompts, guardrails or model needs the evaluation re-run; AI must never publish content, change scores or reveal answers during tests.

## Where things stand
Phases 0-4, the server/web parts of Phase 5 (mobile only typechecked and bundled) and the server/web parts of Phase 6 are delivered and verified as in TEST_REPORT.md. The user must review before Phase 7.

## How to resume in 5 minutes
1. `git status` (should be clean), read `docs/STATUS.md`, `docs/KNOWN_ISSUES.md`.
2. Start PostgreSQL (in the build sandbox it stops between commands: `pg_ctlcluster 16 main start`), then `bash scripts/start.sh`, `bash scripts/health.sh`.
3. Re-run `java backend/Build.java test` (expects 108/108) and, with the app running, `cd tests/e2e && npx playwright test` (expects 22/22).

## Where the Phase 2 code is
- Backend: `backend/src/main/java/app/neetiitpro/content/StudioModule.java` (all new studio routes), `ContentModule.java` (rights gate on publish, `?lang=` translation serving), `identity/IdentityModule.java` (throttling, mobile-only token), `platform/Config.java` (demo-user guard), `seed/SeedLoader.java` (`ScoringValidation` is now public and reused for authoring/import). Migrations `V006` (login failures) and `V007` (rights statuses, feedback, languages, translations, glossary).
- Web: `frontend/web/src/components/studioTools.tsx` (editor, versions, translations, import, rights, feedback, glossary, question form, prerequisites), `pages/Studio.tsx` (tabs), `pages/Reports.tsx`, `components/ReportProblem.tsx`.
- Tests: `backend/src/test/java/app/neetiitpro/{SecurityIT,StudioIT}.java`, `tests/e2e/specs/studio-phase2.spec.ts`, `tests/e2e/global-setup.ts`.
- Docs: `CONTENT_PRODUCTION_PLAN.md`, `API.md`, `DATA_MODEL.md`, `START_HERE.md`, `THIRD_PARTY_LICENSES.md`.
- Packaging: `scripts/package.py` builds the download zip.

## Where the Phase 3 code is
- Backend: `assessment/AssignmentModule.java` (assembler, tests, assignments, gradebook, regrade), `assessment/AssessmentModule.java` (`scoreAttempt` split out of `finalizeAttempt`, `releaseInfo`, window enforcement in `start`, `regrades`/`solutionsWithheld` in `view`), `progress/ProgressModule.java` (repair plan respects withheld solutions), migration `V008`.
- Web: `pages/Teacher.tsx`, student changes in `pages/Tests.tsx` (assignment info, withheld notice, regrade notice, section tabs).
- Tests: `AssignmentIT.java`, `tests/e2e/specs/teaching-phase3.spec.ts`, `scripts/stress-attempts.py`; docs `PERFORMANCE.md`.

## Where the Phase 4 code is
- Backend: `planning/PlanningModule.java` (profile, diagnostic, revision, plan, overrides, notebook, outcomes), migration `V009`, `progress/ProgressModule.evidence` (now public and skips withheld attempts).
- Web: `pages/Plan.tsx` (profile form, plan, diagnostic, notebook, progress signals), routes `/plan`, `/diagnostic`, `/notebook`.
- Tests: `RevisionRulesTest.java`, `PlanningIT.java`, `tests/e2e/specs/planning-phase4.spec.ts`. Rule versions are strings in `PlanningModule`/`MasteryRules`; change a rule by adding a new version, not editing history.

## Where the Phase 5 code is
- Backend: `offline/OfflineModule.java` (manifest, items, sync), `notify/` (`NotificationModule`, `PushAdapter`, `DevLoggingPushAdapter`, `QuietHours`), `platform/Http.java` (gzip, ETag/304 via `ctx.revalidate()`), `content/ContentModule.java` (`?lite=1`, `offlineLesson`), migration `V010`.
- Web: `auth.tsx` (`applyAccessibility`, preferences applied before render), `components/ui.tsx` (text-first `Figure`), `styles.css` (data-attribute preferences).
- Mobile: `frontend/mobile/src/offline.ts` (store, hash check, queue, sync), `src/screens.tsx` (plan, notebook, offline, settings), `src/settings.ts`, `App.tsx`.
- Tests: `OfflineIT`, `NotificationIT`, `notify/QuietHoursTest`, the accessibility test in `planning-phase4.spec.ts`. Docs: `OFFLINE.md`, `NOTIFICATIONS.md`, `MOBILE_PARITY.md`.

## Where the Phase 6 code is
- Backend: `classroom/ClassroomModule.java` (classes, rosters, sessions, attendance, meetings), `doubts/DoubtsModule.java`, `admin/AdminModule.java`, `identity/IdentityModule.java` (password change, forced-change gate via `Principal.mustChangePassword` and `Ctx.path`), `assessment/AssignmentModule.java` (`visibleTo`, `mayManageClass`, class-aware create/list/results; the same visibility fragment is used in `AssessmentModule`, `PlanningModule`, `NotificationModule`), migration `V011`.
- Web: `pages/Institution.tsx` (change password, doubts, classes, meetings, institute), class picker in `pages/Teacher.tsx`, routes in `App.tsx`.
- Tests: `ClassroomIT`, `DoubtsIT`, `AdminIT`, `tests/e2e/specs/institution-phase6.spec.ts` (and the teaching spec now builds a class). Policy: `docs/INSTITUTION.md`.

## Hazards learned the hard way
- Two sessions wrote to this directory concurrently once; keep one writer.
- Never `pkill -f <pattern>` with a pattern that appears in your own command line.
- Sandbox: Maven Central, Gradle portal, Playwright/Chrome downloads and government-PDF downloads are blocked; npm works; PostgreSQL stops between commands.
- Do not edit an applied migration; add `V00N` and append it to `index.txt`.
- E2E tests share the dev database; new tests must be re-runnable (use unique data or clean it in `global-setup.ts`). The duplicate detector will correctly flag a second near-identical import.
- Ambiguous accessible names: use `{ exact: true }` for common labels such as "Text", "Title", "Create draft".

## Next task (only after "proceed")
Phase 8 (MASTER_SPEC §13): commercialisation and production hardening: payments/entitlements/refunds through an adapter with sandbox webhooks, notifications for real, privacy and child-consent implementation review, security review (MFA, recovery, HTTPS, session and secret handling), observability, load/restore/rollback testing, staging, deployment documentation, app-store preparation and a pilot plan. Production credentials, tax/legal configuration and professional reviews are explicit dependencies; prepare deployable artifacts but do not deploy without the user's authorisation.

## Update 7 (both batches)
- After unzipping: `cd frontend/mobile && npm ci` (new: expo-background-task 57.0.24, expo-task-manager 57.0.24), and rebuild the web app. Migrations V020 and V021 apply on start. The backend has four new jars in `backend/libs` (PDFBox 3.0.3, PDFBox IO, FontBox, Commons Logging), checked against Maven Central's checksums.
- Colours: edit `packages/design-tokens/tokens.json`, then `node scripts/gen-tokens.mjs`; `DesignTokensTest` fails if the generated web and mobile files are stale.
- Mobile equations: `node --test frontend/mobile/src/mathparse.test.ts`.
- New settings (all optional, all off by default): `AV_PROVIDER`/`CLAMD_HOST`/`CLAMD_PORT`, `OCR_PROVIDER`/`OCR_URL`/`OCR_API_KEY`, `AI_VISION`. Authoring AI is a separate switch on the Platform page (platform admin) or the institute's AI card.
- Behaviour change: notification email now goes only to confirmed addresses, and existing accounts start unconfirmed (KI-106).

## Update 8
- New page text goes through `node scripts/i18n-extract.mjs <prefix> <file.tsx>` (it needs the TypeScript 5 compiler from `frontend/mobile/node_modules`; run `npm ci` there first). Page components call `tx("key")`; the page area re-mounts when the language's strings arrive.

