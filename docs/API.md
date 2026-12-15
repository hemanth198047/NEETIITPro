# API (v1, Phase 7)

Base: `/api/v1`. Machine-readable contract: `packages/contracts/openapi.json` (every route; verified against code by `scripts/check-contract.py`). Request/response schemas are intentionally loose in Phase 1; typed schemas and generated clients are planned for Phase 2 (ARC-04).

Conventions
- Auth: web uses the HttpOnly `neetiitpro_session` cookie (the token is never in the login JSON for browsers). Native clients send header `X-NeetIITPro-Client: mobile` at login to receive the token in the body, then `Authorization: Bearer <token>`.
- Mutations require `Content-Type: application/json`.
- Errors: `{ "error": CODE, "message": text, "requestId": id }`; common codes `UNAUTHENTICATED`, `FORBIDDEN`, `NOT_FOUND`, `STALE_VERSION` (409, optimistic concurrency), `TOO_MANY_ATTEMPTS` (429), `RIGHTS_UNRESOLVED` (409 on publish), `PREREQUISITE_CYCLE`, `INVALID_QUESTION` (400), `NEVER_PUBLISHED`, `NOT_OPEN` / `ALREADY_ATTEMPTED` (assignment windows), `SOLUTIONS_WITHHELD`, `NO_VERIFIED_SCHEME`, `ONBOARDING_REQUIRED`, `NOT_PLANNED`, `AI_UNAVAILABLE` (409, with the reason), `AI_RATE_LIMITED` / `AI_DAILY_LIMIT` (429), `PASSWORD_CHANGE_REQUIRED` (403: temporary password must be changed), `SEATS_EXHAUSTED`, `TOO_MANY_DOUBTS`, `CLASS_EXISTS`, `TYPE_CHANGED`, `STALE_TRANSLATION`.
- Bandwidth: responses over 1 KB are gzip-compressed when the client sends `Accept-Encoding: gzip`; lessons and offline items carry an `ETag` (`If-None-Match` gets 304); `?lite=1` omits figure SVGs. Everything else is `no-store`.
- Idempotency: practice answers use `clientEventId`; test autosave uses `clientSeq` (older sequence numbers are ignored); `POST /attempts/{id}/submit` is safe to repeat.
- Answer keys, solutions and hints are never returned for a running test; practice returns them only after an answer.
- Timestamps are ISO-8601 UTC; clients display IST.

| Method | Path | Area | Access |
|---|---|---|---|
| GET | `/admin/ai` | Curriculum | session |
| PUT | `/admin/ai` | Curriculum | session |
| GET | `/admin/coverage` | Curriculum | session |
| GET | `/admin/export/roster` | Curriculum | session |
| PUT | `/admin/institute` | Curriculum | session |
| POST | `/admin/notifications/run` | Curriculum | session |
| GET | `/admin/report` | Curriculum | session |
| GET | `/admin/users` | Curriculum | session |
| POST | `/admin/users` | Curriculum | session |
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
| POST | `/auth/login` | Identity | public |
| POST | `/auth/logout` | Identity | session |
| POST | `/auth/sessions/revoke-all` | Identity | session |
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
| GET | `/health` | Operations | public |
| GET | `/lessons` | Lessons | session |
| GET | `/lessons/{id}` | Lessons | session |
| POST | `/lessons/{id}/progress` | Lessons | session |
| POST | `/lessons/{id}/recall` | Lessons | session |
| GET | `/live/provider` | Other | session |
| GET | `/me` | Identity | session |
| PUT | `/me/ai` | Identity | session |
| GET | `/me/attendance` | Identity | session |
| POST | `/me/devices` | Identity | session |
| DELETE | `/me/devices/{did}` | Identity | session |
| GET | `/me/feedback` | Identity | session |
| GET | `/me/notification-prefs` | Identity | session |
| PUT | `/me/notification-prefs` | Identity | session |
| GET | `/me/notifications` | Identity | session |
| GET | `/me/parent-links` | Identity | session |
| POST | `/me/parent-links/{id}/decision` | Identity | session |
| POST | `/me/password` | Identity | session |
| GET | `/me/study-profile` | Identity | session |
| PUT | `/me/study-profile` | Identity | session |
| PUT | `/me/subjects` | Identity | session |
| GET | `/meetings` | Other | session |
| POST | `/meetings` | Other | session |
| POST | `/meetings/{mid}/{action}` | Other | session |
| GET | `/notebook` | Other | session |
| POST | `/notebook/{nid}` | Other | session |
| POST | `/notebook/{nid}/review` | Other | session |
| GET | `/offline/items/{type}/{id}` | Other | session |
| GET | `/offline/manifest` | Other | session |
| POST | `/offline/sync` | Other | session |
| GET | `/parent/children/{sid}/attendance` | Family | session |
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
| GET | `/ready` | Operations | public |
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
| POST | `/studio/questions` | Studio | session |
| PUT | `/studio/questions/{id}` | Studio | session |
| GET | `/studio/rights` | Studio | session |
| GET | `/system` | Operations | public |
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
