# Roadmap

Phases follow MASTER_SPEC §13. Every feature ID and its planned phase is in `docs/FEATURE_MATRIX.md`; nothing was moved to "future enhancements" silently. A phase starts only when the user says "proceed".

| Phase | Theme | Status |
|---|---|---|
| 0 | Discovery and contracts | Done (docs, schema, sources, matrix) - sources partly blocked, see SOURCES/KNOWN_ISSUES |
| 1 | Runnable foundation and learning slice | Built and tested |
| 2 | Curriculum studio and content operations | **Mostly built, awaiting review.** Done: editor, versions/revise/rollback, errata, duplicates, import, rights, localization scaffold, prerequisites, production plan, portable build. Not done: verified syllabus extraction (needs humans), Spring Boot (needs Maven access), symbolic validation, media/asset management, Markdown/PDF import, typed clients |
| 3 | Assessment depth: verified profiles, blueprint assembler, NEET/CBT interfaces, JEE Advanced pairing, scheduled mocks, regrading, stress tests | **Buildable part done, awaiting review.** Done: assembler, teacher tests, windows/assignments, delayed solutions, gradebook, audited regrading, section navigation, stress evidence. Not done: verified profiles and JEE Advanced (human review), OMR/printable, paired papers, accommodations, cohort statistics |
| 4 | Mastery and planning | **Buildable part done, awaiting review.** Done: profile and baseline check, spaced revision, daily planner with overrides, error notebook, four descriptive outcome signals. Not done: parent weekly reports, teacher remediation (needs classes), applying accessibility preferences, calendar time blocks, validated models and studies (need real learners) |
| 5 | Mobile and offline completion | **Server/web parts done; mobile half unverified.** Done: offline manifest/sync with conflict rules, text-first and compression, applied accessibility preferences, notification outbox and quiet hours, parity matrix. Not done: APK/IPA builds, device runs, real push, mobile tests and missing screens |
| 6 | Human support and institution workflows | **Server/web parts done, awaiting review.** Done: classes and class-targeted assignments, attendance, manual-link live sessions, doubts with moderation and SLA, parent-teacher meetings, institute administration with forced password change. Not done: live-class provider, doubt photo scanning/OCR, notifications, heatmaps and remediation, parent weekly reports, SSO/bulk import, mobile screens |
| 7 | Optional AI | **Built; no real model involved, awaiting review.** Done: provider seam, rule-based and HTTP adapters, three-level switches, hint-first tutor, plan explanations, teacher doubt drafts, report-to-teacher, limits/cache/budget/metering/audit, guardrails, evaluation harness and production gate. Not done: any real model call or evaluation, photo-doubt assistance, language help, authoring drafts, legal review |
| 8 | Commercialisation and production hardening | Not started |
| 9 | Academic completeness and validated launch | Not started; content production continues from Phase 2 |

## Backlog highlights carried from Phase 1 (see KNOWN_ISSUES)
Shared design tokens (ARC-03), manual accessibility audit (KI-11, KI-26), PowerShell/Docker/CI execution tests (KI-12, KI-14), upgrade vendored jars and add dependency scanning (KI-18), trusted-proxy handling for login throttling (KI-24).
