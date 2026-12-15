# MASTER SPECIFICATION (verbatim, authoritative)

> Saved verbatim from the product owner's kickoff brief on 2026-10-02. Do not edit the
> specification text below; record interpretations in docs/DECISIONS.md and status in
> docs/FEATURE_MATRIX.md.

---

You are my principal product architect, full-stack implementation engineer, learning designer, assessment engineer, and QA engineer. Build a premium Indian entrance-examination learning platform for students, parents, teachers, mentors, coaching institutes, and academic administrators. Deliver working software, not only a proposal or attractive screens.

Start implementation immediately. Execute Phase 0 and Phase 1 in this session, verify them, then stop at the phase boundary for my confirmation. Subsequently, “proceed” authorizes the next phase. Retain this entire specification in the repository so I never need to paste it again. Never claim you completed the whole platform when only a scaffold, sample curriculum, or mocked integrations exist.

### 1. Outcomes and scope

Support three distinct tracks: NEET-UG; JEE Main Paper 1 for B.E./B.Tech; and JEE Advanced for IIT preparation. Architecture may support additional exams later, but JEE architecture/B.Planning papers are outside the initial scope. Support Class 11, Class 12, repeaters/drop-year learners, bridge prerequisites from Classes 9–10, and learners preparing for both medical and engineering exams. Provide complete published-syllabus coverage, understandable explanations, scientific pictures, solved examples, exercises, revision, practice, tests, doubts, and actionable learning plans on responsive web plus Android and iOS mobile apps.

Aim to support mastery and the highest attainable scores, including a NEET 720 target where the official profile has that maximum. Never guarantee 720, an IIT seat, a rank, or a score improvement. JEE is not a 720-mark exam; model each exam's own score and ranking rules. Do not confuse raw marks, NTA score/percentile, cohort percentile, official rank, and estimated rank.

Quality must mean correctness, comprehension, coverage, accessibility, reliability, and effective feedback—not merely many features. Treat software completeness and academic-content completeness as separate delivery tracks.

### 2. Official curriculum and exam profiles

At project kickoff verify the latest published target-year syllabus, information bulletins, corrigenda, and examination rules from NTA/NMC and the official JEE Advanced organizer. If next year's rules are unpublished, use the latest verified year with a visible year label; never silently assume it applies to the next exam. Record source URLs, document titles, retrieval dates, checksums, extraction provenance, verification status, and reviewer approval in docs/SOURCES.md and an exam-profile registry. Do not fabricate access to unavailable documents. Unverified profiles stay drafts and cannot be advertised as official simulations.

Represent Exam → Year/version → Subject → Unit → Chapter → Section → Topic → Concept → Learning objective. Support Physics and Chemistry shared concepts, Biology with Botany/Zoology views, and Mathematics, without assuming identical exam scope or depth. Cross-map NCERT editions/classes and board curricula to official exam objectives; NCERT mapping is not a replacement for the official syllabus. Include prerequisite relationships, practical/experimental skills where prescribed, deleted/added topics, overlapping concepts, and edition-sensitive changes.

Make duration, question count/types, section rules, choice rules, language, numeric tolerance, positive/negative/partial marks, paper grouping, and submission policy configurable by verified exam version. JEE Advanced requires paper-specific rules and two-paper support; never apply a single fixed scheme to every year. Preserve immutable profile snapshots for attempted tests.

Produce a coverage matrix mapping every official objective to reviewed lessons, examples, exercises, tests, assets, and release status. A syllabus tree can be complete while content is incomplete; show both metrics separately. Monitor source changes periodically and stage diffs for human approval rather than automatically rewriting published content.

### 3. Curriculum and content studio

Each topic package must include objectives, prerequisites, plain-English explanation, intuition/analogy, precise definitions, equations with symbol meanings/units/assumptions, scientific diagrams, progressive worked examples, common mistakes, misconception checks, guided practice, independent exercises, hints, full solutions, recap, flashcards, and linked revision/tests. Offer quick revision, standard explanation, and deeper derivation views. Distinguish helpful analogies from scientific facts. Support formula sheets, derivations, reaction maps, exception tables, experimental setups, Biology labels, concept maps, and dimensional-analysis checks as appropriate.

Support original short videos, captions, transcripts, narration/audio, accessible figures, downloadable authorized notes, and interactive simulations. Use exact SVG/graphing/3D assets for scientific information; generated illustrations must be reviewed and must not substitute for precise diagrams. Give all figures alt text, labels, units, attribution, and license metadata. Simulations must expose assumptions and plausible input ranges. Build a small set of high-value simulations first; scope the rest as backlog.

English is the first fully reviewed content language. Architect localization for Hindi and regional languages including Telugu; show per-language coverage and never call an untranslated or machine-translated syllabus complete. Maintain terminology glossaries, bilingual views, math rendering, content search, and language-specific review status.

Create editor → subject reviewer → approver → published workflow, version history, rollback, feedback/errata, duplicate detection, and asset management. Each academic item records author/source/license, exam-year mapping, validation status, reviewer, and change history. AI drafts remain unpublished until reviewed by qualified humans. Implement symbolic/unit validation and independent solution checks where suitable, while recognizing those checks cannot establish all scientific correctness.

“All exercises” means all exercises in the platform's approved original or licensed curriculum plus legally usable selected past papers and sources—not copying every coaching book. Do not assume publicly accessible NCERT pages, videos, past papers, or commercial question banks are licensed for redistribution. Maintain a rights register and an unresolved-rights queue. Use original seed content where rights are uncertain. Provide ingestion of authorized Markdown/JSON/CSV, rich text, media and PDFs; OCR extraction and auto-tagging require preview/review before import. Report omissions and errors.

### 4. Student learning experience

Implement account onboarding, exam/year/class/language selection, target goals, baseline diagnostic, available weekly study hours, school/coaching schedule, and optional accessibility preferences. Provide a dashboard with today's realistic plan, continue-learning, backlog, revision due, upcoming tests, weaknesses, and progress.

Build prerequisite-aware planning, calendar/time blocks, rescheduling missed work, spaced retrieval, mixed practice, revision cycles, exam countdown, and recovery after breaks. Plans should fit available time and preserve sleep/breaks; avoid punitive streaks. Permit teacher and student overrides with a reason and history.

Include lesson reader, bookmarks, highlights, private notes, search across topics/questions/formulas, collections, personal formula notebook, flashcards, misconception notebook, and one-click revisit of related explanations. Reading or watching alone must not establish mastery. Support active recall and explanation-back checks; self-reported understanding is a separate signal.

Provide topic practice, daily practice problems, prerequisite repair, easy-to-advanced ladders, adaptive revision, previous-year questions where permitted, hints that progressively reveal help, alternate solution methods, and post-answer explanations of distractors. Track wrong, guessed-correct, skipped, slow, and confidently incorrect answers separately. Re-test weaknesses with fresh equivalent questions, not only repeated familiar ones.

Add distraction-light study mode, optional Pomodoro timers, quiet-hour reminders, motivational milestones, private progress celebrations, and opt-in anonymized leaderboards. Time-on-task is approximate and is not evidence of comprehension. Support low-end phones, low bandwidth, text-first mode, and downloadable authorized lessons/practice with offline sync.

### 5. Question bank and assessment engine

Model versioned stems, options, answer keys, mathematical/numeric equivalence, figures, solutions, hints, difficulty, expected time, concept links, skills, cognitive level, source/license, reviewer status, and empirical quality metrics. Support single-select, multi-select with configurable partial scoring, numerical/integer answers, linked passage questions, and other types actually required by verified profiles. Assertion/reason and matching may be learning formats without claiming they occur in every exam.

Implement topic/chapter/unit/full-syllabus tests; teacher assignments; timed/untimed modes; custom quizzes; diagnostic tests; revision tests; scheduled cohort mocks; paired JEE Advanced papers; NEET paper/OMR-style practice and printable authorized papers; JEE CBT-style navigation; and separate accessibility accommodations. If OMR image grading is added, use calibration and a student-confirmed correction screen because image recognition can misread marks.

Provide blueprint-based test assembly, coverage constraints, difficulty balance, question exposure controls, randomization without breaking dependencies, marking-for-review, palette, section navigation, autosave, resume, authoritative server time, expiry, reconnect behavior, confirmation before early submit, and delayed solutions for assigned tests. Prevent answer-key leakage before allowed release. Exams require online authoritative submission; offline practice is a separate mode.

Finalize attempts atomically and idempotently. Pin question and scoring versions at start; never score against mutable current content. Make regrading explicit, audited, and explain changes to affected users. Use separate question-attempt events, final responses, scores, and analytics projections. Test negative/partial scoring, unanswered states, numeric tolerances, timeout/reconnect, repeated submit, concurrent requests, and mid-test content changes.

Provide scorecards, section/topic breakdown, accuracy, speed, negative-mark loss, question-time distribution, confidence calibration, error causes, solution replay, and a prioritized repair plan. Allow students/teachers to classify errors as knowledge gap, misconception, calculation, reading, time pressure, or guessing. Show cohort statistics only for real eligible cohorts with sample size and methodology. Do not fabricate all-India ranks or official percentiles. Estimates require calibrated models, uncertainty intervals, limitations, and sufficient data; omit them until then.

### 6. Personalization and learning measurement

Start with transparent, versioned rules using diagnostic evidence, question difficulty, recency, hints, confidence, and fresh-question performance. Provide mastery states with uncertainty, minimum evidence requirements, forgetting/revision rules, and explainable recommendations. Prevent repeated memorized answers from inflating mastery. Record the algorithm version and evidence behind each recommendation; allow overrides.

Later evaluate knowledge tracing, item response theory, and calibrated score-readiness models against real held-out outcomes. Do not build fake predictive AI or imply observational correlations prove learning effectiveness. Include learning-outcome evaluation, question-quality analysis, teacher review, student usability sessions, and pilot experiments with appropriate consent. Report syllabus mastery, recall retention, accuracy under time pressure, and consistency across fresh mocks separately.

### 7. Parents, teachers, mentors, and institutions

Parents: verified child linking, multiple children, student-visible sharing settings, weekly summaries, syllabus progress, diagnostic/score trends, missed assignments, realistic routine support, actionable weak-area summaries, attendance where relevant, billing, and teacher communications. Provide supportive guidance rather than comparisons or surveillance. Restrict visibility of private notes and sensitive doubt conversations according to approved policy.

Teachers/mentors: verified accounts, classes/batches, roster import, curriculum planning, lesson assignments, original question authoring, test blueprints, scheduled tests, manual review, rubrics where needed, gradebook, attendance, class misconception heatmaps, learner groups, remedial assignments, office hours, doubt queues, feedback, and parent meetings. Distinguish institute-admin access from academic-reviewer access.

Institutions: tenant isolation, campuses/batches, role administration, branding settings, licenses/seats, academic schedules, aggregate reports, exports, and integration APIs. Global content and tenant-private content require different ownership rules. Do not turn Phase 1 into a complete school ERP.

Human doubt support: text/photo submission with upload validation, handwriting/OCR review, subject routing, threaded answers, escalation, SLA/status, helpfulness feedback, and staff moderation. Community discussions must be moderated; no unrestricted adult-minor private messaging. Live classes and recordings should use a provider adapter, attendance, schedules, replay permissions and captions. Do not pretend live streaming works without a configured provider.

### 8. Optional AI with provider independence

The product must remain useful with AI completely disabled. Claude/Cursor/Codex development subscriptions are not production API credentials or free API usage. Runtime AI requires separately configured providers, keys, quotas and budgets.

Build a provider-neutral AI interface, feature-level/admin/tenant/user toggles, metering, timeouts, caching, rate limits, cost caps, auditability, and graceful non-AI fallbacks. Start with approved-content retrieval and a hint-first Socratic tutor; cite exact internal lesson/question versions and distinguish retrieved evidence from generated explanation. Add optional photo-doubt assistance, study-plan explanations, language help, and authoring drafts.

Protect against prompt injection in uploaded material and retrieved content, unauthorized data access, answer leakage during tests, and exposure of private learner information. Never allow AI to publish academic content, change authoritative scores, or invent official announcements. Let users report incorrect answers and escalate to a teacher. Evaluation must measure factual accuracy, mathematical validity, retrieval grounding, hallucination/abstention, unsafe responses, privacy leakage, and cost. No production AI release until agreed evaluation gates pass.

### 9. Business, operations, privacy, and accessibility

Implement admin dashboards for content coverage, users/roles, moderation, support tickets, feature flags, audit logs, analytics, announcements, provider health, usage/costs, subscriptions, coupons, scholarships, refunds, and entitlement controls. Support free lessons/trials, paid plans, family/institution seats, invoices, and India-friendly payments through an adapter with sandbox webhooks, idempotency and signature checks. Production credentials and tax/legal configuration remain explicit release dependencies.

Provide account recovery, secure session revocation, MFA for privileged roles, verified family links, role/object-level authorization, tenant boundaries, upload scanning limits, encryption, secrets management, data export/deletion, retention rules, consent records, notification preferences, and security event alerts. Before launch obtain current professional review of applicable Indian privacy/minor-consent obligations and app-store/payment policies; do not substitute guessed legal claims for implementation requirements. Avoid advertising trackers and selling children's personal data.

Target WCAG 2.2 AA in web design with keyboard/screen-reader support, sufficient contrast, font scaling, captions, non-color status indicators, accessible equations, reduced motion, and usable touch targets. Verify critical mobile accessibility separately. Support IST schedules while storing timestamps consistently. Build notification templates, quiet hours, push/email adapters, and delivery preferences. Permit SMS only with approved provider/configuration and opt-in.

Admissions support may include verified official notices, application deadlines, eligibility links, and counseling information; clearly date each item and avoid guaranteed admission or unverified cutoff predictions. Treat sensitive social/category information as optional and collect only when justified.

### 10. Technical architecture and product design

Unless the existing repository requires a different stack, use a modular-monolith backend with Java 21 LTS/Spring Boot, PostgreSQL and database migrations; React/TypeScript web; React Native/Expo mobile; S3-compatible object storage; and Redis only where justified. Verify compatible current package versions and lock dependencies; document architecture decisions. Do not introduce microservices, Kubernetes, a second primary database, or expensive AI infrastructure without demonstrated need. PostgreSQL search is sufficient initially; add vector retrieval only when required for approved AI features.

Use a monorepo:
- frontend/web
- frontend/mobile
- backend
- packages/contracts (OpenAPI schema/generated clients)
- content/schemas and content/seed
- infra (local containers and deployment configuration)
- scripts (separate Windows PowerShell and Unix start/stop/setup/health/backup scripts)
- docs and tests

Separate identity, tenancy, curriculum, content, media, practice, assessments, progress, planning, doubts, classrooms, notifications, billing, AI adapters, reporting, and operations into backend modules with explicit boundaries. Share API contracts and reusable design tokens; do not force all web UI code into mobile. Use server-validated schemas, pagination, transactional boundaries, idempotency, optimistic concurrency, observable jobs, and retry policies.

Design an original, polished, calm, student-first interface: strong typography, readable scientific content, consistent spacing, informative charts, restrained color, excellent empty/error/loading states, and layouts validated on phones and desktops. Learning and test screens take precedence over decorative dashboards. Create meaningful student/parent/teacher/admin flows and mobile navigation. No dead buttons or fake metrics in production views.

Offline lessons/practice need local storage, resumable downloads, content version manifests, storage management, queued events, idempotent sync and documented conflict resolution. Cached access is bounded by entitlement policy. Explain offline limitations. Test mobile builds on Android; report whether iOS builds were actually verified and what requires macOS/signing.

### 11. Reliability, verification, and release gates

Implement unit tests for scoring and planning, API/database integration tests for authorization/tenancy/attempt lifecycle, web E2E tests for the learning cycle and all core roles, mobile smoke tests, accessibility checks, and offline/reconnect tests. CI must run lint/typechecks/tests/builds and secrets/dependency checks. Do not claim unexecuted tests passed.

Set measurable budgets: initial target p95 normal API response below 500 ms excluding media/AI at an explicitly measured workload, web Core Web Vitals targets on agreed mid-range devices, and reliable assessment submission. These are acceptance targets, not fabricated benchmark results. Load-test gradually with documented dataset, infrastructure, active concurrent sessions, autosave rates, and simulated submissions; report resource use and bottlenecks. User count is not concurrency. No 20,000-user claim without evidence.

Provide structured redacted logs, metrics, tracing where useful, error reporting, health/readiness endpoints, migrations, backup/restore scripts, a verified restore exercise, retention, staging/production separation, deployment/rollback runbooks and cost estimates. Define recovery objectives before launch and verify against tests. Never modify an existing client server or deploy production without my explicit authorization.

Security and content-release gates must include independently reviewed academic samples, no critical authorization/scoring defects, tested source/rights tracking, realistic content coverage, and unresolved risks clearly documented. “Platform ready” does not mean “complete NEET/JEE curriculum ready.”

### 12. Portable development memory and handoff

The repository is the source of truth across Claude, Cursor, and Codex. Create and maintain:
- AGENTS.md: universal architecture, commands, conventions, tests, phase/approval rules.
- CLAUDE.md and .cursor/rules/project.mdc: short pointers to AGENTS.md and authoritative docs; verify the tool's supported rule syntax. Avoid duplicated diverging specifications.
- docs/MASTER_SPEC.md: this entire prompt.
- docs/FEATURE_MATRIX.md: stable feature IDs, role, phase, dependencies, acceptance criteria, status and test evidence for every requirement above.
- docs/ARCHITECTURE.md, docs/DECISIONS.md, docs/DATA_MODEL.md, docs/API.md, docs/SOURCES.md, docs/CONTENT_PIPELINE.md.
- docs/CONTENT_COVERAGE.csv: official objective IDs and per-content/per-language review coverage.
- docs/ROADMAP.md, docs/STATUS.md, docs/HANDOFF.md, docs/KNOWN_ISSUES.md and docs/TEST_REPORT.md.
- docs/RUNBOOK.md with exact beginner-friendly setup/start/stop/reset/backup steps for Windows and Unix, environment variables and safe troubleshooting.
- .env.example without secrets; locked dependencies and reproducible seed/migration commands.

Before every session read AGENTS.md, MASTER_SPEC, STATUS, HANDOFF, relevant decisions, and git status. Inspect existing code before changing it. Do not overwrite another tool's work, reinitialize the project, change stack casually, or assume chat history exists. One tool writes to a branch at a time; separate branches/worktrees are required for concurrent writers. Do not delegate to other agents unless I authorize it. Make scoped reversible changes, preserve uncommitted work, and never force-push or destroy data.

At each checkpoint record completed feature IDs, modified paths, exact commands/results, known defects, required credentials/human reviews, content coverage, next task, and branch/commit where available. Commit only relevant work when authorized by repository policy; never claim a commit exists if it does not. Before context/tool limits, write a handoff and stop at a safe boundary. Never depend on paid proprietary builder formats or conversation memory.

### 13. Phased implementation

Phase 0 — Discovery and contracts: inspect repository; preserve existing work; save complete specification and portable guidance; verify available official profiles; record unavailable sources; create feature matrix, content schema, architecture/data model, phase acceptance criteria, sources/rights register, cost assumptions, and backlog. Make reasonable reversible decisions rather than asking a long questionnaire.

Phase 1 — Runnable foundation and real learning slice: scaffold web, mobile, backend and local infrastructure; implement real login/roles/parent-link approval and basic tenant boundaries; migrations; syllabus-version models; content authoring/review states; lesson/practice/test/progress APIs; accessible web learning flow and a mobile lesson/practice flow against the same API. Seed original demo lessons in Physics, Chemistry, Biology and Mathematics, with at least two reviewed-as-demo scientific figures per subject package, three worked examples and ten questions per package. Agent-authored seeds remain visibly “demo, academic review pending”; they are not production-certified. Seed only a verified complete syllabus map; if verification is blocked use a labeled partial map and report the blocker. Include no-AI mode, working start/stop scripts, automated score/authorization tests and a runbook. Demonstrate sign in → lesson → practice → short timed test → score → remediation. This phase must work with real local persistence, not browser-only mocks. Stop for confirmation.

Phase 2 — Curriculum studio and content operations: full author/reviewer/publisher workflow, authorized imports, exact figures/media, localization scaffold, prerequisite mapping, version/errata/rollback and coverage dashboard. Produce an academic-content production plan with staffing, throughput, review cost and quality gates. Expand reviewed content incrementally; never invent thousands of finished lessons to fill screens.

Phase 3 — Assessment depth: verified exam profiles, production question-bank workflows, blueprint assembler, NEET/CBT interfaces, JEE Advanced paper pairing and scoring, robust timers/autosave/reconnect/submission, analytics, teacher assignments, scheduled mocks and print/OMR workflow. Stress-test correctness and concurrent submissions.

Phase 4 — Mastery and planning: diagnostics, evidence-based mastery, spaced revision, misconception/error notebook, transparent adaptive rules, student calendar, parent reports, teacher remediation and outcome measurement.

Phase 5 — Mobile and offline completion: Android/iOS feature parity matrix, download/sync conflicts, low-bandwidth mode, accessibility, push notifications and actual build/installation checks. Mobile work begins in Phase 1; this phase completes it.

Phase 6 — Human support and institution workflows: doubts/mentors/moderation, classes/attendance, live-class adapter, family meetings, institute administration and operational support.

Phase 7 — Optional AI: approved-content retrieval, tutor/doubt assistance, provider abstraction, cost controls, staff drafting tools, evaluations, toggles and non-AI fallbacks.

Phase 8 — Commercialization and production hardening: payments/entitlements/refunds, notifications, privacy and child-consent implementation review, security review, observability, load/restore/rollback testing, staging, deployment documentation, app-store release preparation and pilot plan. Prepare deployable artifacts but await production authorization.

Phase 9 — Academic completeness and validated launch: complete every target-year official syllabus objective with reviewed licensed/original lessons, examples, assets, exercises and tests in each advertised complete language. Complete educator review and student pilots, fix measured gaps, disclose residual limitations and release only against agreed academic/software gates. Content production proceeds throughout earlier phases and is not deferred until Phase 9. Keep institutional scaling and advanced predictive models as subsequent evidence-driven work.

Do not silently move omitted features into “future enhancements.” Every specified feature must retain its ID and planned phase; document dependencies, justified changes and approval requirements. Infrastructure blocked by missing credentials should use explicit development adapters, while independent work continues. Report the blocker and never describe a stub as integrated production functionality.

### 14. Definition of phase completion and immediate action

At each phase end provide: working behavior; feature IDs done/pending; exact local run commands; tests actually run and their results; screenshots or artifacts where possible; academic review/coverage status; blockers and limitations; HANDOFF path; and the next phase's concrete scope. Do not continue past a phase boundary without my confirmation.

Now inspect the workspace and execute Phase 0 plus Phase 1. Begin with a short implementation update, then create files, run migrations, build, run the relevant tests, fix failures and demonstrate the working slice. If this environment cannot execute code, say so accurately and produce the files you can; do not pretend to have run anything. Only ask a question if a missing answer blocks a non-reversible decision; otherwise choose documented sensible defaults and proceed.
