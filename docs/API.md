# API (v1, Phase 8)

Base: `/api/v1`. Machine-readable contract: `packages/contracts/openapi.json` (every route; verified against code by `scripts/check-contract.py`). Request/response schemas are intentionally loose in Phase 1; typed schemas and generated clients are planned for Phase 2 (ARC-04).

Conventions
- Auth: web uses the HttpOnly `neetiitpro_session` cookie (the token is never in the login JSON for browsers). Native clients send header `X-NeetIITPro-Client: mobile` at login to receive the token in the body, then `Authorization: Bearer <token>`.
- Mutations require `Content-Type: application/json`.
- Errors: `{ "error": CODE, "message": text, "requestId": id }`; common codes `UNAUTHENTICATED`, `FORBIDDEN`, `NOT_FOUND`, `STALE_VERSION` (409, optimistic concurrency), `TOO_MANY_ATTEMPTS` (429), `RIGHTS_UNRESOLVED` (409 on publish), `PREREQUISITE_CYCLE`, `INVALID_QUESTION` (400), `NEVER_PUBLISHED`, `NOT_OPEN` / `ALREADY_ATTEMPTED` (assignment windows), `SOLUTIONS_WITHHELD`, `NO_VERIFIED_SCHEME`, `ONBOARDING_REQUIRED`, `NOT_PLANNED`, `AI_UNAVAILABLE` (409, with the reason), `AI_RATE_LIMITED` / `AI_DAILY_LIMIT` (429), `PASSWORD_CHANGE_REQUIRED` (403: temporary password must be changed), `SEATS_EXHAUSTED`, `TOO_MANY_DOUBTS`, `CLASS_EXISTS`, `TYPE_CHANGED`, `STALE_TRANSLATION`.
- Bandwidth: responses over 1 KB are gzip-compressed when the client sends `Accept-Encoding: gzip`; lessons and offline items carry an `ETag` (`If-None-Match` gets 304); `?lite=1` omits figure SVGs. Everything else is `no-store`.
- Idempotency: practice answers use `clientEventId`; test autosave uses `clientSeq` (older sequence numbers are ignored); `POST /attempts/{id}/submit` is safe to repeat.
- Answer keys, solutions and hints are never returned for a running test; practice returns them only after an answer.
- Timestamps are ISO-8601 UTC; clients display IST.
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
| GET | `/admin/billing/coupons` | Billing | session |
| POST | `/admin/billing/coupons` | Billing | session |
| PUT | `/admin/billing/enforcement` | Billing | session |
| GET | `/admin/billing/refunds` | Billing | session |
| POST | `/admin/billing/refunds/{rid}/decide` | Billing | session |
| POST | `/admin/billing/scholarships` | Billing | session |
| GET | `/admin/billing/summary` | Billing | session |
| GET | `/admin/coverage` | Curriculum | session |
| GET | `/admin/export/roster` | Privacy | session |
| PUT | `/admin/institute` | Curriculum | session |
| POST | `/admin/legal-notices` | Privacy | session |
| POST | `/admin/notifications/run` | Curriculum | session |
| GET | `/admin/plans` | Billing | session |
| PUT | `/admin/plans/{pid}` | Billing | session |
| GET | `/admin/privacy/requests` | Privacy | session |
| POST | `/admin/privacy/requests/{rid}/decide` | Privacy | session |
| GET | `/admin/report` | Curriculum | session |
| POST | `/admin/retention/run` | Privacy | session |
| GET | `/admin/tax` | Billing | session |
| PUT | `/admin/tax` | Billing | session |
| GET | `/admin/users` | Curriculum | session |
| POST | `/admin/users` | Curriculum | session |
| PUT | `/admin/users/{uid}/date-of-birth` | Privacy | session |
| POST | `/admin/users/{uid}/roles` | Curriculum | session |
| POST | `/admin/users/{uid}/status` | Curriculum | session |
| POST | `/ai/doubts/{did}/suggest` | Other | session |
| POST | `/ai/interactions/{iid}/report` | Other | session |
| POST | `/ai/plan/explain` | Other | session |
| GET | `/ai/status` | Other | session |
| POST | `/ai/tutor` | Other | session |
| GET | `/attempts/{id}` | Assessments | session |
| GET | `/attempts/{id}/remediation` | Assessments | session |
| PUT | `/attempts/{id}/responses/{questionId}` | Assessments | session |
| POST | `/attempts/{id}/submit` | Assessments | session |
| POST | `/auth/forgot` | Security | none |
| POST | `/auth/login` | Identity | none |
| POST | `/auth/logout` | Identity | session |
| POST | `/auth/mfa` | Security | none |
| POST | `/auth/reset` | Security | none |
| POST | `/auth/sessions/revoke-all` | Identity | session |
| POST | `/billing/checkout` | Billing | session |
| GET | `/billing/orders` | Billing | session |
| POST | `/billing/orders/{oid}/refund-request` | Billing | session |
| GET | `/billing/plans` | Billing | session |
| POST | `/billing/sandbox/{oid}/{outcome}` | Billing | session |
| POST | `/billing/trial` | Billing | session |
| POST | `/billing/webhook/{provider}` | Billing | none |
| GET | `/classes` | Other | session |
| POST | `/classes` | Other | session |
| GET | `/classes/{cid}` | Other | session |
| GET | `/classes/{cid}/sessions` | Other | session |
| POST | `/classes/{cid}/sessions` | Other | session |
| POST | `/classes/{cid}/students` | Other | session |
| DELETE | `/classes/{cid}/students/{sid}` | Other | session |
| POST | `/classes/{cid}/teachers` | Other | session |
| GET | `/curriculum/concepts` | Curriculum | session |
| GET | `/dashboard` | Progress | session |
| GET | `/dev/outbox` | Operations | none |
| GET | `/diagnostic` | Other | session |
| GET | `/doubts` | Other | session |
| POST | `/doubts` | Other | session |
| GET | `/doubts/attachments/{aid}` | Other | session |
| GET | `/doubts/stats` | Other | session |
| GET | `/doubts/{did}` | Other | session |
| POST | `/doubts/{did}/escalate` | Other | session |
| POST | `/doubts/{did}/feedback` | Other | session |
| POST | `/doubts/{did}/messages` | Other | session |
| POST | `/doubts/{did}/messages/{mid}/hide` | Other | session |
| POST | `/doubts/{did}/messages/{mid}/report` | Other | session |
| POST | `/doubts/{did}/resolve` | Other | session |
| GET | `/exam-profiles` | Curriculum | session |
| GET | `/exam-profiles/{id}/syllabus` | Curriculum | session |
| POST | `/feedback` | Studio | session |
| GET | `/glossary` | Studio | session |
| GET | `/health` | Operations | none |
| GET | `/legal/notices` | Privacy | none |
| GET | `/lessons` | Lessons | session |
| GET | `/lessons/{id}` | Lessons | session |
| POST | `/lessons/{id}/progress` | Lessons | session |
| POST | `/lessons/{id}/recall` | Lessons | session |
| GET | `/live/provider` | Other | session |
| GET | `/me` | Identity | session |
| PUT | `/me/ai` | Identity | session |
| GET | `/me/attendance` | Identity | session |
| GET | `/me/consents` | Privacy | session |
| POST | `/me/consents` | Privacy | session |
| POST | `/me/deletion-request` | Privacy | session |
| POST | `/me/devices` | Identity | session |
| DELETE | `/me/devices/{did}` | Identity | session |
| GET | `/me/entitlement` | Billing | session |
| GET | `/me/export` | Privacy | session |
| GET | `/me/feedback` | Identity | session |
| GET | `/me/guardian-status` | Privacy | session |
| POST | `/me/mfa/disable` | Security | session |
| POST | `/me/mfa/enable` | Security | session |
| POST | `/me/mfa/setup` | Security | session |
| GET | `/me/notification-prefs` | Identity | session |
| PUT | `/me/notification-prefs` | Identity | session |
| GET | `/me/notifications` | Identity | session |
| GET | `/me/parent-links` | Identity | session |
| POST | `/me/parent-links/{id}/decision` | Identity | session |
| POST | `/me/password` | Identity | session |
| GET | `/me/security` | Security | session |
| GET | `/me/study-profile` | Identity | session |
| PUT | `/me/study-profile` | Identity | session |
| PUT | `/me/subjects` | Identity | session |
| GET | `/meetings` | Other | session |
| POST | `/meetings` | Other | session |
| POST | `/meetings/{mid}/{action}` | Other | session |
| GET | `/metrics` | Operations | none |
| GET | `/notebook` | Other | session |
| POST | `/notebook/{nid}` | Other | session |
| POST | `/notebook/{nid}/review` | Other | session |
| GET | `/notices` | Notices | session |
| GET | `/offline/items/{type}/{id}` | Other | session |
| GET | `/offline/manifest` | Other | session |
| POST | `/offline/sync` | Other | session |
| GET | `/parent/children/{sid}/attendance` | Family | session |
| POST | `/parent/children/{sid}/consent` | Privacy | session |
| GET | `/parent/children/{studentId}/summary` | Family | session |
| GET | `/parent/links` | Family | session |
| POST | `/parent/links` | Family | session |
| POST | `/plan/items/{iid}/override` | Other | session |
| GET | `/plan/today` | Other | session |
| GET | `/plan/week` | Other | session |
| POST | `/practice/answer` | Practice | session |
| GET | `/practice/next` | Practice | session |
| GET | `/practice/questions/{id}/hints/{index}` | Practice | session |
| GET | `/progress/mastery` | Progress | session |
| GET | `/progress/outcomes` | Progress | session |
| GET | `/ready` | Operations | none |
| GET | `/revision` | Other | session |
| GET | `/sessions/{sid}/attendance` | Other | session |
| PUT | `/sessions/{sid}/attendance` | Other | session |
| POST | `/sessions/{sid}/cancel` | Other | session |
| PUT | `/sessions/{sid}/replay` | Other | session |
| GET | `/sources` | Curriculum | session |
| DELETE | `/studio/concepts/{code}/prerequisites` | Studio | session |
| POST | `/studio/concepts/{code}/prerequisites` | Studio | session |
| GET | `/studio/dashboard` | Studio | session |
| GET | `/studio/feedback` | Studio | session |
| POST | `/studio/feedback/{fid}/resolve` | Studio | session |
| POST | `/studio/glossary` | Studio | session |
| POST | `/studio/glossary/{gid}/approve` | Studio | session |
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
| GET | `/studio/languages` | Studio | session |
| POST | `/studio/lessons` | Studio | session |
| PUT | `/studio/lessons/{id}` | Studio | session |
| GET | `/studio/lessons/{id}/translations` | Studio | session |
| PUT | `/studio/lessons/{id}/translations/{lang}` | Studio | session |
| POST | `/studio/lessons/{id}/translations/{lang}/transition` | Studio | session |
| GET | `/studio/notices` | Notices | session |
| POST | `/studio/notices` | Notices | session |
| PUT | `/studio/notices/{nid}` | Notices | session |
| POST | `/studio/notices/{nid}/close` | Notices | session |
| POST | `/studio/notices/{nid}/publish` | Notices | session |
| POST | `/studio/questions` | Studio | session |
| PUT | `/studio/questions/{id}` | Studio | session |
| GET | `/studio/rights` | Studio | session |
| GET | `/system` | Operations | none |
| GET | `/teacher/assignments` | Other | session |
| POST | `/teacher/assignments` | Other | session |
| GET | `/teacher/assignments/{aid}/results` | Other | session |
| POST | `/teacher/plan/items/{iid}/override` | Other | session |
| GET | `/teacher/tests` | Other | session |
| POST | `/teacher/tests` | Other | session |
| POST | `/teacher/tests/assemble` | Other | session |
| POST | `/teacher/tests/{tid}/regrade` | Other | session |
| GET | `/tests` | Assessments | session |
| POST | `/tests/{id}/attempts` | Assessments | session |

Regenerate with `python3 scripts/gen-openapi.py`, regenerate this table from the JSON, then run `python3 scripts/check-contract.py`.
