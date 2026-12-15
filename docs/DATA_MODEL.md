# Data model (PostgreSQL 16, migrations V001-V013)

Source of truth: `backend/src/main/resources/db/migration/*.sql` (applied in order, SHA-256 recorded in `schema_migrations`; an edited applied migration is refused).

| Area | Tables | Notes |
|---|---|---|
| Identity & tenancy | `tenants`, `users`, `user_roles`, `sessions`, `student_profiles`, `parent_links`, `audit_log` | Roles are rows in `user_roles`; sessions store only a SHA-256 of the token; `parent_links` status PENDING/APPROVED/REJECTED/REVOKED, same tenant only. |
| Sources & exams | `sources`, `exam_profiles`, `syllabus_nodes`, `concepts`, `concept_prerequisites`, `syllabus_concept_map` | `exam_profiles.status` DRAFT/VERIFIED + `rules_sha256`; `sources.sha256`, `human_reviewer`, `human_reviewed_on` are NULL until real. `syllabus_nodes.verification`: VERIFIED / EXTRACTED_PENDING_REVIEW / UNVERIFIED_PARTIAL. |
| Security | `login_failures` | Failure-only throttling keys (hashed email + address, or address) with timestamps; older than 1 day are pruned. |
| Content | `content_items`, `lesson_versions`, `question_versions`, `figures`, `workflow_events` | `content_items` holds workflow and academic status per item; version rows are immutable (content hash recorded). `rights_status` and `license` per item; `language` on lesson versions. |
| Learning | `lesson_progress`, `practice_responses` | Practice rows record outcome (correct, guessed-correct, wrong, confidently wrong, skipped, partial), slow flag, confidence, hints, time. Mastery is **computed** from these rows by `mastery-rules-v1`; there is no stored mastery table yet. |
| Assessment | `tests`, `test_attempts`, `attempt_items`, `attempt_responses`, `attempt_events` | Attempts pin `question_version` per item and a `scheme_snapshot` (+hash); finalisation is guarded by `row_version`. Events, final responses and scores are separate. |

Phase 2 additions (V007): `content_feedback` (learner errata with status and outcome note; reporter identity is stored but never shown to content staff), `languages` (en, hi, te), `lesson_translations` (one row per lesson and language; origin HUMAN or MACHINE_ASSISTED; status DRAFT/IN_REVIEW/APPROVED; `source_version` ties it to the English version it translates), `glossary_terms` (PROPOSED/APPROVED), and `content_items.rights_status` extended to ORIGINAL, LICENSED, UNRESOLVED, ATTESTED_PENDING_REVIEW, REJECTED plus `rights_note` and `source_note`.

Phase 3 additions (V008): `test_assignments` (tenant, test, opens/closes, solution release policy), `tests.assigned_only/created_by/blueprint` (teacher-built tests are reachable only through an assignment; the blueprint is kept for repeatability), `test_attempts.assignment_id` with a unique index on (assignment, student) so one attempt per student is enforced by the database, and `attempt_regrades` (attempt, question, from/to version, old/new score, reason, actor).

Phase 4 additions (V009): `student_profiles` gained goal, study days per week, exam date (entered by the student), quiet hours, accessibility preferences and `onboarded_at`; `plan_items` (one row per student, date, kind and reference, with status, reason and rule version) and `plan_item_history` (every override with actor, role and reason); `error_notebook` (one row per wrong answer with a suggested cause and, separately, the student's own cause and note). Mastery, revision due dates and outcome signals are computed on demand from `practice_responses` and released test results; nothing is stored for them.

Phase 5 additions (V010): `practice_responses.source` (ONLINE or OFFLINE), `devices` (push token per user and platform), `notification_prefs`, `notification_outbox` (category, text, `deliver_after`, status where `LOGGED_DEV` means only a development log line was written, de-duplication key). Offline downloads live on the device, not in the database.

Phase 6 additions (V011): `classes`, `class_teachers`, `class_members`, `test_assignments.class_id` (NULL = institute-wide, admins only), `class_sessions` (manual meeting link, replay link and release flag, captions flag), `attendance`, `staff_subjects`, `doubts` (status, assigned teacher, SLA due time, helpfulness), `doubt_messages` (author role, hidden/reported flags, moderator reason), `doubt_attachments` (PNG/JPEG bytes in the database), `meetings`, and on existing tables `tenants.seat_limit/display_title/brand_color` and `users.must_change_password`.

Phase 7 additions (V013): `ai_settings` (institute switch, per-helper switches, daily limit, monthly budget), `ai_user_prefs` (a person's own switch), `ai_usage` (one row per call: feature, provider, model, status, tokens, cost, time; never text), `ai_interactions` (the reply shown, its citations, flagged/escalated state), `ai_cache` (validated replies, per institute, 24 hours). V012 renames the demo student.

Not yet modelled (planned): classes/batches, assignments, doubts, plans/calendar, notebooks, notifications, entitlements/billing, media/asset records, question translations, mastery snapshots.
