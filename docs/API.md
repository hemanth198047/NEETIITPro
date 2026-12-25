# API (v1)

Base: `/api/v1`. Machine-readable contract: `packages/contracts/openapi.json` (every route; verified against code by `scripts/check-contract.py`). Request/response schemas are intentionally loose. The web and mobile apps use a client generated from this file by scripts/gen-api-client.mjs: routes and path parameters are typed, bodies are not (ARC-04).

Conventions
- Auth: web uses the HttpOnly `neetiitpro_session` cookie (the token is never in the login JSON for browsers). Native clients send header `X-NeetIITPro-Client: mobile` at login to receive the token in the body, then `Authorization: Bearer <token>`.
- Mutations require `Content-Type: application/json`.
- Errors: `{ "error": CODE, "message": text, "requestId": id }`; common codes `UNAUTHENTICATED`, `FORBIDDEN`, `NOT_FOUND`, `STALE_VERSION` (409, optimistic concurrency), `TOO_MANY_ATTEMPTS` (429), `RIGHTS_UNRESOLVED` (409 on publish), `PREREQUISITE_CYCLE`, `INVALID_QUESTION` (400), `NEVER_PUBLISHED`, `NOT_OPEN` / `ALREADY_ATTEMPTED` (assignment windows), `SOLUTIONS_WITHHELD`, `NO_VERIFIED_SCHEME`, `ONBOARDING_REQUIRED`, `NOT_PLANNED`, `AI_UNAVAILABLE` (409, with the reason), `AI_RATE_LIMITED` / `AI_DAILY_LIMIT` (429), `PASSWORD_CHANGE_REQUIRED` (403: temporary password must be changed), `SEATS_EXHAUSTED`, `TOO_MANY_DOUBTS`, `CLASS_EXISTS`, `TYPE_CHANGED`, `STALE_TRANSLATION`.
- Bandwidth: responses over 1 KB are gzip-compressed when the client sends `Accept-Encoding: gzip`; lessons and offline items carry an `ETag` (`If-None-Match` gets 304); `?lite=1` omits figure SVGs. Everything else is `no-store`.
- Idempotency: practice answers use `clientEventId`; test autosave uses `clientSeq` (older sequence numbers are ignored); `POST /attempts/{id}/submit` is safe to repeat.
- Answer keys, solutions and hints are never returned for a running test; practice returns them only after an answer.
- Timestamps are ISO-8601 UTC; clients display IST.
- Integration (`/integration/roster`, `/gradebook`, `/attendance`): an institute admin creates a read-only key under Operations; send `Authorization: ApiKey <key>`. Keys are stored only as a SHA-256 hash and carry scopes; responses never include emails, phone numbers or answers.
- Uploads (`POST /studio/assets`): JSON with the file as base64, at most 21.5 MB per request; doubts with a photo (`POST /doubts`, `/doubts/{did}/messages`) 3 MB; every other request body is limited to 1 MB. A larger body gets `413 PAYLOAD_TOO_LARGE` (never a truncated read).
- Interface strings: `GET /i18n/{lang}` (hi, te) is public and returns only strings a second person approved; clients fall back to English.
- Further codes: `FEATURE_OFF` (404, a feature switch is off for the institute), `IN_ACTIVE_TEST` (409: the question is in a test the learner is sitting), `MEDIA_RULES`, `FILE_TYPE`, `CONTACT_DETAILS`, `RIGHTS_FIRST`, `PLACEHOLDERS`, `NOT_SHARED` (403: the student chose not to share it), `PAYLOAD_TOO_LARGE` (413).
- **Sign-in with two-step sign-in (Phase 8):** if the account has it on, `POST /auth/login` answers `{ "mfaRequired": true, "challenge": "..." }` and no session; finish with `POST /auth/mfa { challenge, code }` (6-digit code or a backup code; 5 minutes; 5 wrong codes end the challenge with 429). Privileged roles outside dev get 403 `MFA_ENROLLMENT_REQUIRED` on everything except `/me`, `/me/mfa/*` and sign-out until enrolled; `/me` reports `mfaEnrollmentRequired`. A temporary password is changed first.
- **Recovery:** `POST /auth/forgot { email }` always answers the same; `POST /auth/reset { token, newPassword }` (single use, 30 minutes, signs out every session); `RESET_LINK_INVALID` otherwise.
- **Payments:** `POST /billing/checkout { planId, idempotencyKey (8-80 chars), couponCode?, studentIds? }` creates an order (the same key returns the same order, also when sent simultaneously; a single-use coupon is reserved here). Only a signed webhook makes it paid: `POST /billing/webhook/{provider}` with header `X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256 of "<t>." + raw body with PAYMENT_WEBHOOK_SECRET>`, tolerance 300 s; body `{ "id": eventId, "type": "payment.succeeded" | "payment.failed" | "refund.processed", "data": { orderId, amountMinor } | { refundId } }`. Events are processed once per (provider, id); the amount must match the order. Codes: `PAYMENTS_NOT_CONFIGURED` (503), `COUPON_INVALID` / `COUPON_EXPIRED` / `COUPON_USED_UP` / `COUPON_NOT_FOR_PLAN` (400), `IDEMPOTENCY_CONFLICT`, `REFUND_EXISTS`, `NOT_REFUNDABLE`, `ALREADY_DECIDED` (409), `INVALID_SIGNATURE` (400), `WEBHOOKS_NOT_CONFIGURED` (503), `PAYMENT_REQUIRED` (402, only for offline downloads and the AI tutor when the institute enforces plans).
- **Privacy:** `GET/POST /me/consents`, `POST /parent/children/{sid}/consent`, `GET /me/export`, `POST /me/deletion-request` (409 `ALREADY_REQUESTED`), admin `GET /admin/privacy/requests`, `POST /admin/privacy/requests/{rid}/decide { approve }`, platform admin `POST /admin/retention/run`.
- **Admission notices:** `GET /notices[?exam=]` (any signed-in person: published, unexpired, with a disclaimer); staff `GET/POST /studio/notices`, `PUT /studio/notices/{nid}` (author's own draft), `POST .../publish { sourceChecked: true }` (approver, not the author), `POST .../close { reason }`. Codes: `SOURCE_REQUIRED`, `PROMISE_NOT_ALLOWED`, `UNVERIFIED_CUTOFF`, `DATES_REQUIRED` (400), `SOURCE_NOT_CHECKED` (400), `NOT_A_DRAFT`, `ALREADY_PAST`, `ALREADY_CLOSED` (409).
- **Tax and prices (platform admin):** `GET/PUT /admin/tax { mode: NOT_REGISTERED|REGISTERED, legalName, address, gstin, sacCode, ratePercent, confirm: true }`, `GET /admin/plans`, `PUT /admin/plans/{pid} { priceMinor, active?, confirm: true }`. Checkout accepts `billingState` (GST state code). Outside dev, checkout answers 503 `TAX_NOT_CONFIGURED` or `PRICE_NOT_CONFIRMED` until both are confirmed. Orders show `documentKind` (`RECEIPT` or `TAX_INVOICE`), a `tax` breakdown for tax invoices, and `creditNote` after a full refund. Codes: `GSTIN_INVALID`, `SAC_INVALID`, `NOT_SUPPORTED`, `CONFIRMATION_REQUIRED`.
- **Legal notices and minors:** `GET /legal/notices` (no sign-in), `POST /admin/legal-notices { kind, version, url, summary, legallyReviewed: true }` (platform admin; 409 `VERSION_EXISTS`), `PUT /admin/users/{uid}/date-of-birth { dateOfBirth | null }` (institute admin, own students), `GET /me/guardian-status`. Where the guardian policy is on, a student under 18 or without a recorded date of birth gets 403 `GUARDIAN_CONSENT_REQUIRED` everywhere except their account, consents, parent-link approval, export, deletion request and notices; `/me` reports `guardianConsentRequired`.
- **Metrics:** `GET /metrics` (Prometheus text). Open in dev; elsewhere `Authorization: Bearer $METRICS_TOKEN`, and absent (404) without a configured token.

| Method | Path | Area | Access |
|---|---|---|---|
| GET | `/admin/ai` | Curriculum | session |
| PUT | `/admin/ai` | Curriculum | session |
| GET | `/admin/announcements` | Operations | session |
| POST | `/admin/announcements` | Operations | session |
| POST | `/admin/announcements/{aid}/withdraw` | Operations | session |
| GET | `/admin/api-keys` | Operations | session |
| POST | `/admin/api-keys` | Operations | session |
| POST | `/admin/api-keys/{kid}/revoke` | Operations | session |
| GET | `/admin/audit` | Operations | session |
| GET | `/admin/billing/coupons` | Billing | session |
| POST | `/admin/billing/coupons` | Billing | session |
| PUT | `/admin/billing/enforcement` | Billing | session |
| GET | `/admin/billing/refunds` | Billing | session |
| POST | `/admin/billing/refunds/{rid}/decide` | Billing | session |
| POST | `/admin/billing/scholarships` | Billing | session |
| GET | `/admin/billing/summary` | Billing | session |
| PUT | `/admin/branding/logo` | Operations | session |
| GET | `/admin/campuses` | Operations | session |
| POST | `/admin/campuses` | Operations | session |
| PUT | `/admin/classes/{cid}/campus` | Operations | session |
| GET | `/admin/coverage` | Curriculum | session |
| GET | `/admin/export/roster` | Privacy | session |
| GET | `/admin/flags` | Operations | session |
| PUT | `/admin/flags/{key}` | Operations | session |
| PUT | `/admin/institute` | Curriculum | session |
| POST | `/admin/legal-notices` | Privacy | session |
| POST | `/admin/notifications/run` | Operations | session |
| POST | `/admin/notifications/weekly-summaries` | Operations | session |
| GET | `/admin/plans` | Billing | session |
| PUT | `/admin/plans/{pid}` | Billing | session |
| GET | `/admin/privacy/requests` | Privacy | session |
| POST | `/admin/privacy/requests/{rid}/decide` | Privacy | session |
| GET | `/admin/providers` | Operations | session |
| GET | `/admin/report` | Curriculum | session |
| POST | `/admin/retention/run` | Privacy | session |
| GET | `/admin/settings` | Curriculum | session |
| PUT | `/admin/settings` | Curriculum | session |
| POST | `/admin/settings/ai/models` | Curriculum | session |
| POST | `/admin/settings/ai/test` | Curriculum | session |
| GET | `/admin/source-checks` | Operations | session |
| POST | `/admin/source-checks/{cid}/decision` | Operations | session |
| POST | `/admin/sources/check` | Operations | session |
| GET | `/admin/support/tickets` | Operations | session |
| GET | `/admin/tax` | Billing | session |
| PUT | `/admin/tax` | Billing | session |
| GET | `/admin/usage` | Operations | session |
| GET | `/admin/users` | Curriculum | session |
| POST | `/admin/users` | Curriculum | session |
| PUT | `/admin/users/{uid}/date-of-birth` | Privacy | session |
| POST | `/admin/users/{uid}/roles` | Curriculum | session |
| POST | `/admin/users/{uid}/status` | Curriculum | session |
| POST | `/ai/doubts/{did}/suggest` | AI | session |
| POST | `/ai/explain` | AI | session |
| POST | `/ai/interactions/{iid}/report` | AI | session |
| POST | `/ai/plan/explain` | AI | session |
| POST | `/ai/question-draft` | AI | session |
| GET | `/ai/status` | AI | session |
| POST | `/ai/translate-draft` | AI | session |
| POST | `/ai/tutor` | AI | session |
| GET | `/announcements` | Operations | session |
| GET | `/assets/{aid}` | Studio | session |
| GET | `/attempts/{id}` | Assessments | session |
| DELETE | `/attempts/{id}/error-causes/{questionId}` | Assessments | session |
| PUT | `/attempts/{id}/error-causes/{questionId}` | Assessments | session |
| GET | `/attempts/{id}/remediation` | Assessments | session |
| PUT | `/attempts/{id}/responses/{questionId}` | Assessments | session |
| GET | `/attempts/{id}/scorecard` | Assessments | session |
| POST | `/attempts/{id}/submit` | Assessments | session |
| POST | `/attempts/{id}/visits/{questionId}` | Assessments | session |
| POST | `/auth/forgot` | Security | public |
| POST | `/auth/login` | Identity | public |
| POST | `/auth/logout` | Identity | session |
| POST | `/auth/mfa` | Security | public |
| POST | `/auth/reset` | Security | public |
| POST | `/auth/sessions/revoke-all` | Identity | session |
| POST | `/auth/verify-email` | Identity | public |
| POST | `/billing/checkout` | Billing | session |
| GET | `/billing/orders` | Billing | session |
| POST | `/billing/orders/{oid}/refund-request` | Billing | session |
| GET | `/billing/plans` | Billing | session |
| POST | `/billing/sandbox/{oid}/{outcome}` | Billing | session |
| POST | `/billing/trial` | Billing | session |
| POST | `/billing/webhook/{provider}` | Billing | public |
| GET | `/branding` | Operations | session |
| POST | `/clarity` | Launch | session |
| GET | `/classes` | Classes | session |
| POST | `/classes` | Classes | session |
| GET | `/classes/{cid}` | Classes | session |
| GET | `/classes/{cid}/groups` | Classes | session |
| POST | `/classes/{cid}/groups` | Classes | session |
| DELETE | `/classes/{cid}/groups/{gid}` | Classes | session |
| GET | `/classes/{cid}/heatmap` | Classes | session |
| GET | `/classes/{cid}/office-hours` | Classes | session |
| POST | `/classes/{cid}/office-hours` | Classes | session |
| GET | `/classes/{cid}/rubric-scores` | Classes | session |
| POST | `/classes/{cid}/rubric-scores` | Classes | session |
| GET | `/classes/{cid}/sessions` | Classes | session |
| POST | `/classes/{cid}/sessions` | Classes | session |
| POST | `/classes/{cid}/students` | Classes | session |
| DELETE | `/classes/{cid}/students/{sid}` | Classes | session |
| POST | `/classes/{cid}/teachers` | Classes | session |
| GET | `/classes/{cid}/topic-plan` | Classes | session |
| PUT | `/classes/{cid}/topic-plan` | Classes | session |
| GET | `/community/moderation` | Community | session |
| POST | `/community/moderation/{type}/{tid}/{decision}` | Community | session |
| GET | `/community/posts` | Community | session |
| POST | `/community/posts` | Community | session |
| GET | `/community/posts/{pid}` | Community | session |
| POST | `/community/posts/{pid}/replies` | Community | session |
| POST | `/community/report` | Community | session |
| GET | `/curriculum/concepts` | Curriculum | session |
| GET | `/dashboard` | Progress | session |
| GET | `/dev/outbox` | Operations | public |
| GET | `/diagnostic` | Planning | session |
| GET | `/doubts` | Doubts | session |
| POST | `/doubts` | Doubts | session |
| GET | `/doubts/attachments/{aid}` | Doubts | session |
| POST | `/doubts/attachments/{aid}/read-text` | Doubts | session |
| GET | `/doubts/stats` | Doubts | session |
| GET | `/doubts/{did}` | Doubts | session |
| POST | `/doubts/{did}/escalate` | Doubts | session |
| POST | `/doubts/{did}/feedback` | Doubts | session |
| POST | `/doubts/{did}/messages` | Doubts | session |
| POST | `/doubts/{did}/messages/{mid}/hide` | Doubts | session |
| POST | `/doubts/{did}/messages/{mid}/report` | Doubts | session |
| POST | `/doubts/{did}/resolve` | Doubts | session |
| GET | `/exam-profiles` | Curriculum | session |
| GET | `/exam-profiles/{id}/syllabus` | Curriculum | session |
| POST | `/feedback` | Studio | session |
| GET | `/gaps/chapters` | Other | session |
| GET | `/gaps/check/{concept}` | Other | session |
| GET | `/glossary` | Studio | session |
| GET | `/health` | Operations | public |
| GET | `/i18n/{lang}` | Interface strings | public |
| GET | `/integration/attendance` | Integration | API key |
| GET | `/integration/gradebook` | Integration | API key |
| GET | `/integration/roster` | Integration | API key |
| POST | `/launch/attestations` | Launch | session |
| PUT | `/launch/gates` | Launch | session |
| GET | `/launch/readiness` | Launch | session |
| GET | `/launch/settings` | Launch | session |
| PUT | `/launch/sourcing/{exam}/{subject}` | Launch | session |
| GET | `/launch/status` | Launch | session |
| GET | `/leaderboard` | Study tools | session |
| GET | `/legal/notices` | Privacy | public |
| GET | `/lessons` | Lessons | session |
| GET | `/lessons/{id}` | Lessons | session |
| GET | `/lessons/{id}/notes` | Lessons | session |
| POST | `/lessons/{id}/progress` | Lessons | session |
| POST | `/lessons/{id}/recall` | Lessons | session |
| GET | `/live/provider` | Classes | session |
| GET | `/me` | Identity | session |
| PUT | `/me/ai` | Identity | session |
| GET | `/me/attendance` | Identity | session |
| GET | `/me/bookmarks` | Study tools | session |
| PUT | `/me/bookmarks` | Study tools | session |
| DELETE | `/me/bookmarks/{type}/{iid}` | Study tools | session |
| POST | `/me/calendar-blocks` | Identity | session |
| DELETE | `/me/calendar-blocks/{bid}` | Identity | session |
| GET | `/me/calibration` | Study tools | session |
| GET | `/me/consents` | Privacy | session |
| POST | `/me/consents` | Privacy | session |
| GET | `/me/daily-practice` | Study tools | session |
| POST | `/me/deletion-request` | Privacy | session |
| POST | `/me/devices` | Identity | session |
| DELETE | `/me/devices/{did}` | Identity | session |
| GET | `/me/diagnosis` | Identity | session |
| POST | `/me/email/verify-request` | Identity | session |
| GET | `/me/entitlement` | Billing | session |
| GET | `/me/export` | Privacy | session |
| GET | `/me/feedback` | Identity | session |
| GET | `/me/flags` | Identity | session |
| GET | `/me/flashcards/due` | Study tools | session |
| POST | `/me/flashcards/review` | Study tools | session |
| GET | `/me/formulas` | Study tools | session |
| POST | `/me/formulas` | Study tools | session |
| POST | `/me/formulas/from-lesson` | Study tools | session |
| DELETE | `/me/formulas/{fid}` | Study tools | session |
| GET | `/me/growth` | Identity | session |
| GET | `/me/guardian-status` | Privacy | session |
| GET | `/me/highlights` | Study tools | session |
| POST | `/me/highlights` | Study tools | session |
| DELETE | `/me/highlights/{hid}` | Study tools | session |
| PUT | `/me/leaderboard` | Study tools | session |
| POST | `/me/mfa/disable` | Security | session |
| POST | `/me/mfa/enable` | Security | session |
| POST | `/me/mfa/setup` | Security | session |
| GET | `/me/milestones` | Study tools | session |
| GET | `/me/notes` | Study tools | session |
| POST | `/me/notes` | Study tools | session |
| DELETE | `/me/notes/{nid}` | Study tools | session |
| PUT | `/me/notes/{nid}` | Study tools | session |
| GET | `/me/notification-prefs` | Identity | session |
| PUT | `/me/notification-prefs` | Identity | session |
| GET | `/me/notifications` | Identity | session |
| GET | `/me/omr` | Study tools | session |
| POST | `/me/omr/{eid}/{decision}` | Study tools | session |
| GET | `/me/parent-links` | Identity | session |
| POST | `/me/parent-links/{id}/decision` | Identity | session |
| POST | `/me/password` | Identity | session |
| PUT | `/me/phone` | Identity | session |
| GET | `/me/pyq` | Study tools | session |
| GET | `/me/rubric-scores` | Study tools | session |
| GET | `/me/search` | Study tools | session |
| GET | `/me/security` | Security | session |
| GET | `/me/sharing` | Study tools | session |
| PUT | `/me/sharing` | Study tools | session |
| GET | `/me/study-profile` | Identity | session |
| PUT | `/me/study-profile` | Identity | session |
| GET | `/me/study-sessions` | Study tools | session |
| POST | `/me/study-sessions` | Study tools | session |
| POST | `/me/study-sessions/{sid}/end` | Study tools | session |
| PUT | `/me/subjects` | Identity | session |
| GET | `/me/test-pairs` | Assessments | session |
| GET | `/me/timetable` | Identity | session |
| POST | `/me/timetable` | Identity | session |
| DELETE | `/me/timetable/{tid}` | Identity | session |
| GET | `/me/topic-plan` | Study tools | session |
| GET | `/meetings` | Meetings | session |
| POST | `/meetings` | Meetings | session |
| POST | `/meetings/{mid}/{action}` | Meetings | session |
| GET | `/metrics` | Operations | public |
| GET | `/notebook` | Planning | session |
| POST | `/notebook/by-question` | Planning | session |
| POST | `/notebook/{nid}` | Planning | session |
| POST | `/notebook/{nid}/review` | Planning | session |
| GET | `/notices` | Notices | session |
| DELETE | `/office-hours/{oid}/book` | Classes | session |
| POST | `/office-hours/{oid}/book` | Classes | session |
| POST | `/office-hours/{oid}/cancel` | Classes | session |
| GET | `/offline/items/{type}/{id}` | Offline | session |
| GET | `/offline/manifest` | Offline | session |
| POST | `/offline/sync` | Offline | session |
| GET | `/parent/children/{sid}/attendance` | Family | session |
| POST | `/parent/children/{sid}/consent` | Privacy | session |
| GET | `/parent/children/{sid}/weekly` | Family | session |
| GET | `/parent/children/{studentId}/diagnosis` | Family | session |
| GET | `/parent/children/{studentId}/growth` | Family | session |
| GET | `/parent/children/{studentId}/summary` | Family | session |
| GET | `/parent/links` | Family | session |
| POST | `/parent/links` | Family | session |
| GET | `/plan/calendar` | Planning | session |
| GET | `/plan/calendar.ics` | Planning | session |
| POST | `/plan/items/{iid}/override` | Planning | session |
| POST | `/plan/items/{iid}/schedule` | Planning | session |
| GET | `/plan/today` | Planning | session |
| GET | `/plan/week` | Planning | session |
| POST | `/practice/answer` | Practice | session |
| GET | `/practice/next` | Practice | session |
| GET | `/practice/questions/{id}` | Practice | session |
| GET | `/practice/questions/{id}/guide` | Practice | session |
| GET | `/practice/questions/{id}/hints/{index}` | Practice | session |
| GET | `/practice/questions/{qid}/alt-solutions` | Practice | session |
| GET | `/progress/mastery` | Progress | session |
| GET | `/progress/outcomes` | Progress | session |
| GET | `/ready` | Operations | public |
| GET | `/revision` | Planning | session |
| GET | `/sessions/{sid}/attendance` | Classes | session |
| PUT | `/sessions/{sid}/attendance` | Classes | session |
| POST | `/sessions/{sid}/cancel` | Classes | session |
| PUT | `/sessions/{sid}/replay` | Classes | session |
| GET | `/sources` | Curriculum | session |
| POST | `/studio/alt-solutions/{aid}/approve` | Studio | session |
| GET | `/studio/assets` | Studio | session |
| POST | `/studio/assets` | Studio | session |
| GET | `/studio/audits` | Studio | session |
| POST | `/studio/audits` | Studio | session |
| GET | `/studio/audits/{bid}` | Studio | session |
| POST | `/studio/audits/{bid}/close` | Studio | session |
| PUT | `/studio/audits/{bid}/items/{type}/{iid}` | Studio | session |
| POST | `/studio/check/expressions` | Studio | session |
| POST | `/studio/check/units` | Studio | session |
| DELETE | `/studio/concepts/{code}/prerequisites` | Studio | session |
| POST | `/studio/concepts/{code}/prerequisites` | Studio | session |
| GET | `/studio/dashboard` | Studio | session |
| GET | `/studio/feedback` | Studio | session |
| POST | `/studio/feedback/{fid}/resolve` | Studio | session |
| POST | `/studio/glossary` | Studio | session |
| POST | `/studio/glossary/{gid}/approve` | Studio | session |
| POST | `/studio/import/pdf` | Studio | session |
| POST | `/studio/import/questions/commit` | Studio | session |
| POST | `/studio/import/questions/preview` | Studio | session |
| GET | `/studio/items` | Studio | session |
| GET | `/studio/items/{type}/{id}` | Studio | session |
| GET | `/studio/items/{type}/{id}/duplicates` | Studio | session |
| POST | `/studio/items/{type}/{id}/revise` | Studio | session |
| POST | `/studio/items/{type}/{id}/rights` | Studio | session |
| POST | `/studio/items/{type}/{id}/rollback` | Studio | session |
| POST | `/studio/items/{type}/{id}/transition` | Studio | session |
| GET | `/studio/items/{type}/{id}/versions` | Studio | session |
| PUT | `/studio/items/{type}/{iid}/provenance` | Studio | session |
| GET | `/studio/key-checks` | Studio | session |
| GET | `/studio/languages` | Studio | session |
| POST | `/studio/lessons` | Studio | session |
| POST | `/studio/lessons/import-markdown` | Studio | session |
| PUT | `/studio/lessons/{id}` | Studio | session |
| GET | `/studio/lessons/{id}/translations` | Studio | session |
| PUT | `/studio/lessons/{id}/translations/{lang}` | Studio | session |
| POST | `/studio/lessons/{id}/translations/{lang}/transition` | Studio | session |
| GET | `/studio/notices` | Notices | session |
| POST | `/studio/notices` | Notices | session |
| PUT | `/studio/notices/{nid}` | Notices | session |
| POST | `/studio/notices/{nid}/close` | Notices | session |
| POST | `/studio/notices/{nid}/publish` | Notices | session |
| GET | `/studio/passages` | Studio | session |
| POST | `/studio/passages` | Studio | session |
| DELETE | `/studio/passages/{pid}` | Studio | session |
| PUT | `/studio/passages/{pid}/translations/{lang}` | Studio | session |
| POST | `/studio/passages/{pid}/translations/{lang}/approve` | Studio | session |
| GET | `/studio/pilot-report` | Studio | session |
| POST | `/studio/questions` | Studio | session |
| PUT | `/studio/questions/{id}` | Studio | session |
| GET | `/studio/questions/{qid}/alt-solutions` | Studio | session |
| POST | `/studio/questions/{qid}/alt-solutions` | Studio | session |
| GET | `/studio/questions/{qid}/key-check` | Studio | session |
| POST | `/studio/questions/{qid}/key-check` | Studio | session |
| PUT | `/studio/questions/{qid}/pyq` | Studio | session |
| GET | `/studio/questions/{qid}/translations` | Studio | session |
| PUT | `/studio/questions/{qid}/translations/{lang}` | Studio | session |
| POST | `/studio/questions/{qid}/translations/{lang}/approve` | Studio | session |
| GET | `/studio/rights` | Studio | session |
| POST | `/studio/syllabus/import` | Studio | session |
| GET | `/studio/syllabus/{pid}` | Studio | session |
| PUT | `/studio/syllabus/{pid}/nodes/{nid}` | Studio | session |
| PUT | `/studio/syllabus/{pid}/nodes/{nid}/concepts` | Studio | session |
| POST | `/studio/syllabus/{pid}/sign-off` | Studio | session |
| POST | `/studio/syllabus/{pid}/verify` | Studio | session |
| GET | `/studio/ui-strings/{lang}` | Studio | session |
| PUT | `/studio/ui-strings/{lang}/{key}` | Studio | session |
| POST | `/studio/ui-strings/{lang}/{key}/approve` | Studio | session |
| GET | `/support/tickets` | Support | session |
| POST | `/support/tickets` | Support | session |
| GET | `/support/tickets/{tid}` | Support | session |
| POST | `/support/tickets/{tid}/close` | Support | session |
| POST | `/support/tickets/{tid}/messages` | Support | session |
| GET | `/system` | Operations | public |
| GET | `/teacher/assignments` | Teaching | session |
| POST | `/teacher/assignments` | Teaching | session |
| GET | `/teacher/assignments/{aid}/accommodations` | Teaching | session |
| PUT | `/teacher/assignments/{aid}/accommodations/{sid}` | Teaching | session |
| POST | `/teacher/assignments/{aid}/omr` | Teaching | session |
| GET | `/teacher/assignments/{aid}/paper` | Teaching | session |
| POST | `/teacher/assignments/{aid}/remedial` | Teaching | session |
| GET | `/teacher/assignments/{aid}/results` | Teaching | session |
| GET | `/teacher/assignments/{aid}/statistics` | Teaching | session |
| POST | `/teacher/plan/items/{iid}/override` | Teaching | session |
| GET | `/teacher/rubrics` | Teaching | session |
| POST | `/teacher/rubrics` | Teaching | session |
| GET | `/teacher/test-pairs` | Assessments | session |
| POST | `/teacher/test-pairs` | Assessments | session |
| DELETE | `/teacher/test-pairs/{pid}` | Assessments | session |
| GET | `/teacher/test-pairs/{pid}/results` | Assessments | session |
| GET | `/teacher/tests` | Teaching | session |
| POST | `/teacher/tests` | Teaching | session |
| POST | `/teacher/tests/assemble` | Teaching | session |
| POST | `/teacher/tests/{tid}/key-policy` | Teaching | session |
| POST | `/teacher/tests/{tid}/regrade` | Teaching | session |
| GET | `/tests` | Assessments | session |
| POST | `/tests/{id}/attempts` | Assessments | session |

Regenerate with `python3 scripts/gen-openapi.py`, regenerate this table from the JSON, then run `python3 scripts/check-contract.py`.
