# Test report - updates 7 to 11

## Update 11 (redesign, Settings page, complete syllabus) - RAN (2026-12-24)
| What | Result |
|---|---|
| Backend, fresh test database | 267/267 (new: SettingsIT 4, AiCatalogTest 5, SyllabusSeedTest 3; OfflineIT now compares lesson by lesson) |
| Browser (Playwright, fresh dev database) | 52/52 (new: landing page axe check, settings-update11, syllabus-update11) |
| Upgrade of an existing dev database | V023 and V024 applied; old partial syllabus nodes removed; full trees seeded (NEET 612, JEE Main 503, JEE Advanced 565 nodes); 95 notes stored as AI drafts; an imported 2027 map left alone |
| Generators | `gen-content.py --check`, `gen-tokens.mjs`, OpenAPI and API client (351 routes), feature matrix: up to date |
| Web typecheck and build | clean |
| Not run | any real AI service (hosts blocked here; fake service only), Windows, phone app, screen readers |

## Update 9 (start/stop scripts) - RAN (2026-12-24)
| What | Result |
|---|---|
| Dev, fresh copy, no local PostgreSQL (only Docker) | `start` started the database container, compiled, installed and built the web app, server ready in 25 s; sign-in 200; status, backup, restore into scratch (row counts), refusal to restore over live, reset (refused without confirmation, then emptied), start after reset re-seeded, `stop --all`, start with the database container stopped |
| Staging (`start staging`) | image built from `infra/prod/Dockerfile`, settings file generated (mode 600), first accounts created; sign-in forced password change and two-step enrolment; demo accounts refused (401); `appEnv` staging; backup; restart kept data and created no new accounts; stop; reset deleted the volume |
| Production (`start production --site=localhost`) | refused without a site address when not interactive; built and started db, app, Caddy; HTTPS through the real Caddy 2.10.2 (local certificate), HTTP to HTTPS redirect (308), HSTS, metrics 404 from outside; first platform admin created; second start backed up first; `create-admin ... institute` worked; settings, first-accounts file and backups mode 600; `reset-db production` refused; stop |
| Mobile (`mobile`) | installed the app's libraries, chose the computer's network address, Expo bundler started (stopped after 4 minutes by the test) |
| PowerShell wrappers | all `.ps1` files parse; health, backup, stop and start run under PowerShell 7.5.4 on Linux |
| Other scripts | all Python and Node scripts parse; contract 347/347; API client, design tokens, OpenAPI and feature matrix regenerate with no change; `smoke-latency.py` ran; `stress-attempts.py` and `stress-billing.py` PASS; `package.py` builds the download zip without secrets |
| Backend / browser | 255/255; 48/48; server log without errors; mobile typecheck and Android/iOS bundles |

Base images: Docker Hub was blocked, so `postgres:16`, `eclipse-temurin:21`, `node:22-bookworm-slim` and `caddy:2` were local stand-ins (Ubuntu 24.04 packages, Node 22, the real Caddy binary). The project's files were used unchanged. Bugs found and fixed: the empty-setting comment problem in `prod.env.example`, the `compose run` first-account command, the launcher passing dev settings (such as `DB_PASSWORD`) to Docker Compose, a comment-repair pattern that crossed lines, an invalid default admin email for `localhost`, staging's port clash with Expo. **Not run:** Windows itself and the `.cmd` files, macOS, the real Docker Hub images, a public certificate, a phone.

## Update 8, part C (generated API client) - RAN (2026-12-24, final build, fresh databases)
| Suite | Result |
|---|---|
| Backend | **255 passed, 0 failed** (new ApiClientTest; shown to fail when openapi.json changes without regenerating) |
| Browser | **48 passed, 0 failed**; server log had no errors |
| Web typecheck and build; mobile typecheck; Android and iOS bundles; mobile equation parser 3/3 | passed |
| Compile-time path check | a probe file with an unknown route, a GET-only path used with POST, a DELETE without its id and a missing path parameter failed to compile on web and mobile, as intended |
| API client freshness | `node scripts/gen-api-client.mjs --check`: up to date, 347 routes |

Failure met: one backend run had PostgreSQL stopped (177 connection errors); re-run on a fresh database, 255/255. Not run: the mobile app on a phone.

## Update 8, part B (Spring Boot) - RAN (2026-12-24, final build, fresh databases)
| Suite | Result |
|---|---|
| Backend | **254 passed, 0 failed** (252 unchanged tests on the Spring server, plus new SpringWebIT 2: mapped routes equal the contract; 404/405/trailing slash/gzip/security headers) |
| Browser | **48 passed, 0 failed**; server log had no errors |
| API contract | 347 = 347 (read from the Spring annotations) |
| Production start-up checks | 21 cases, all as expected |
| Manual probes (curl) | 404, 405, 415, 400 bad JSON, 413 over 1 MB, SPA fallback, encoded path values, HEAD, no Tomcat version on refused paths, HTTP/1.0 health check with bash |

Failures met and fixed: the first route-equality test compared paths without the `/api/v1` server prefix the spec uses (test fixed, code unchanged). Not run: Docker image build (no Docker here), Windows, load tests on Tomcat.

## Update 8, part A - RAN (2026-12-24, fresh databases)
| Suite | Result |
|---|---|
| Backend | **252 passed, 0 failed** (new FinishingIT 2: doubt-photo OCR with a fake OCR server, student language help with the rule-based adapter and a fake AI server) |
| Browser | **48 passed, 0 failed** (new `update8.spec.ts`: an approved Hindi string replaces the page heading, the rest stays English) with all ~1,760 extracted page strings in place |
| Web typecheck and build; mobile typecheck; Android and iOS bundles | passed |
| API contract | 347 = 347 |

Failure met and fixed: the lesson-section explanation looked the section up in the search index, which skips very short sections; it now reads the lesson itself.
NOT run: the mobile test runner and calendar on a phone, a real OCR service or AI model, a translated page read by a native speaker.


## Batch 2 and final runs - RAN (2026-12-24, final build, fresh databases)
| Suite | Result |
|---|---|
| Backend `java backend/Build.java test` | **250 passed, 0 failed**. New in batch 2: CalendarIT 2, EmailVerificationIT 3, AiDraftIT 3 (rule-based adapter and a fake AI server), ScheduleTest 2, DesignTokensTest 1 |
| Browser `npx playwright test` | **47 passed, 0 failed, twice in a row on the same database** (new `update7-batch2.spec.ts`: timetable and calendar, email confirmation; axe on each) |
| Mobile equation parser `node --test` | 3 passed |
| Design tokens `node scripts/gen-tokens.mjs --check` | up to date |
| Web typecheck and build (main bundle 494 kB, 135 kB gzip); mobile typecheck; Android and iOS bundles (1.9 MB each) | passed |
| API contract | 345 routes in code = 345 in spec |

Failures met and fixed in batch 2: the AI usage log refused the new features (a database check listed only the old ones); authors' AI drafts could not see demo lessons; a calendar test assumed which plan item came first; the plan page's headings briefly matched an older browser test before saving (a real timing bug, fixed by keeping "Today" only on the today view); a new browser test matched labels too loosely.

NOT run: the mobile app on a phone (storage screen, background sync, equations), any real AI model, real email, a screen reader.

## Batch 1 - RAN (2026-12-24, fresh databases)
| Suite | Result |
|---|---|
| Backend `java backend/Build.java test` | **239 passed, 0 failed**. New: GroupRemedialIT 2, PassagePairCbtIT 3, ScanPdfIT 2 (fake ClamAV daemon, fake OCR server, PDFs made with PDFBox), PdfParseTest 3 |
| Browser `npx playwright test` | **45 passed, 0 failed** (new `update7-batch1.spec.ts`: CBT instructions, palette states surviving a reload, language switch; PDF import and passages; paired papers; axe on each) |
| Mobile equations `node --test frontend/mobile/src/mathparse.test.ts` | 3 passed (every equation in the seed content parses) |
| Web typecheck and build; mobile typecheck and Android/iOS bundles | passed |
| API contract | 333 routes in code = 333 in spec |
| Production start-up checks | 6 new cases (AV and OCR settings): invalid ones stop the server with a clear message; valid ones start |

Failures met and fixed: web DELETE requests had no JSON content type and were refused (real bug, all deletes from the web app); a guardian-consent test depended on test order (proved by running it after LaunchIT with the old code: it failed); PDF options on the stem line were not recognised; a new browser test picked a disabled "Take again" button; one older browser test used the renamed "Language" label.

NOT run: a real ClamAV, a real OCR service, scanned or complex real PDFs (two columns, equations, Hindi), the mobile app on a device (equation drawing), screen readers.

# Update 6 (Phase 9 recreated + completion work)

## Final runs - RAN (2026-12-23, final build, fresh databases)
| Suite | Result |
|---|---|
| Backend `java backend/Build.java test` | **229 passed, 0 failed** (fresh `neetiitpro_test`). New: StudyToolsIT 8, ScorecardIT 1, TeachingExtrasIT 4, OpsIT 7, ContentToolsIT 6, ChannelsIT 2, ProvidersIT 5, NotificationDeliveryIT 3, PrivacyIT +1, MathCheckTest 3, ScorecardRulesTest 3, FlashcardScheduleTest 2, MediaPolicyTest 2, UiStringsTest 1; QualityIT, LaunchIT, SyllabusIT (Phase 9, recreated); stronger PlanningIT, DoubtsIT, QualityIT, NotificationIT assertions |
| Browser `npx playwright test` (server `AI_ENABLED=true AI_PROVIDER=extractive`, fresh `neetiitpro`) | **42 passed, 0 failed, twice in a row on the same database** (re-runnable). New `completion-phase10.spec.ts` (6, with axe scans of every new screen) |
| Web typecheck and build | passed; main bundle 466 kB (128 kB gzip), new pages load on demand |
| Mobile typecheck, Metro bundles Android + iOS | passed (1.8 MB each) |
| API contract | 320 routes in code = 320 in spec |
| Production-mode start-up checks | 15 cases: defaults and all-valid real-provider settings start; every bad setting (SMTP without host, password without TLS to a remote host, bad SMTP port, unknown push or live provider, SMS over http, Razorpay without keys or webhook secret, Jitsi without URL, media origin with a path, bad job intervals) stops the server with a clear message |
| A regression test proves its bug | the key-policy test was run with the fix removed: it failed ("the policy is shown even though the marks did not change"), and passed with the fix |

## Failures met on the way (all fixed in the code, none by weakening a test)
- Uploads over about 730 KB were cut at 1 MB (DoubtsIT's "over 2 MB" check had only passed because of that cut); now refused with 413 above per-route limits.
- Key policy notes were not stored when marks did not change (intermittent: depended on whether the paper answer was right); the test now sets the correct answer on purpose.
- Authors could not translate their own questions (browser test); the translations endpoint now carries the English.
- Two controls named "Language" after the menu-language control was added (browser tests); renamed "Menu language" and the old specs use exact labels.
- My own browser test used a timestamp in a community post title, which the server rightly refused as a phone number; the test now uses letters.
- Earlier targeted runs found: an ambiguous SQL column (alternate methods), `-x^2` precedence, interface strings read from the wrong folder, export/erasure missing the new tables, a test-order dependence in ClassroomIT.

## NOT run
Any real provider (SMTP, Expo/FCM/APNs, SMS gateway, Razorpay, Jitsi, a video host); the source monitor against the real official sites; the mobile app on a device (push registration, study screen); Windows scripts; Docker images; screen readers; load tests for the new endpoints (the Phase 3/8 stress scripts were not re-run).

Environment: Linux build sandbox (2 vCPU), JDK 21, Node 24, PostgreSQL 16, bundled Chromium. Only **RAN** items were executed.


## Phase 8 follow-up - RAN (2026-10-04)
| Suite | Result |
|---|---|
| Backend `java backend/Build.java test` | **171 passed, 0 failed** (new: NoticesIT 3, CommerceSetupIT 3, LegalIT 3, AccountSecurityIT teacher test) |
| Browser `npx playwright test` | **32 passed, 0 failed** (new `compliance-phase8.spec.ts`: notice drafted by an author, refused for a promise, published by a different approver, seen by a student; GST set-up -> confirmed price -> tax invoice with CGST/SGST -> refund -> credit note; date of birth recorded; legal notice published and used by a consent) |
| Web build, web and mobile typecheck | passed |
| API contract | 181 routes in code = 181 in spec |
| NOT run | the guardian-consent page in a browser or on a phone (dev policy off); mobile on a device; any real tax filing, payment or email provider |

Environment as below (Linux, 1 vCPU, JDK 21, Node 22, PostgreSQL 16, bundled Chromium). Runs on 2026-10-04. Only **RAN** items were executed.

## Phase 8 - RAN

| Suite | Command | Result |
|---|---|---|
| Backend unit + integration | `java backend/Build.java test` | **161 tests, 161 passed, 0 failed** (final run, after every code change). New: TotpTest, WebhookSignerTest, SecurityPolicyTest (3), AccountSecurityIT (4), BillingIT (9), PrivacyIT (5), ObservabilityIT (3), BootstrapIT (3). Earlier runs on the way: 150/150, 154/154, 158/158 |
| Regression test proves its bug | BootstrapIT MFA-gate test run with the fix removed, then restored | failed without the fix, passed with it |
| Browser E2E | `cd tests/e2e && npx playwright test` (server with `AI_ENABLED=true AI_PROVIDER=extractive`) | **29 passed, 0 failed, in three full runs** (the last on the final build; the suite is re-runnable). New `commerce-phase8.spec.ts` (5): password reset by emailed link, MFA set-up and sign-in with a real TOTP code, sandbox purchase -> refund approved by the admin, consent + data download + approved erasure, phone layout; axe scans on all new screens |
| Two older specs that failed for reasons unrelated to Phase 8 | first full run | `planning-phase4` fails **every Sunday** (6 study days make Sunday a rest day with nothing planned) -> spec now uses 7 days; `ai-phase7` doubt-draft test only passed on databases where the teacher already answered Physics -> teacher now picks the subject before the doubt is asked, and global-setup resets teacher subjects. Neither assertion was weakened |
| Web typecheck + build, mobile typecheck, Metro bundles Android + iOS | as below | passed |
| API contract | `python3 scripts/gen-openapi.py && python3 scripts/check-contract.py` | 167 routes in code = 167 in spec |
| Assessment stress (Phase 3 script, same levels) | `stress-attempts.py` 100/25, 100/60, 100/100, 300/60, 600/100 | 0 errors, all consistency checks held; p95 autosave at 600/100: 474 ms (Phase 3: 565 ms) |
| **Billing concurrency (new)** | `stress-billing.py --students 200 --concurrency 50` | first run FAILED (HTTP 500 on simultaneous identical checkouts; coupon loser failed after paying) -> fixed -> **PASS**: 0 errors, one order per key, one invoice per paid order, unique invoice numbers, each webhook processed once, each coupon redeemed once, 0 orders failed after payment |
| Production-mode boot (no Docker) | `APP_ENV=production` java start with various settings | refuses without MFA key and with unknown payment provider; no demo users; metrics 401/200 by token; dev outbox 404 |
| First-admin rehearsal in production mode | `CreateAdmin` + scripted sign-in with computed TOTP codes | passed after fixing the MFA-gate lock-out it found |
| Backup / upgrade / rollback / restore | real Phase 7 build vs Phase 8 build, `scripts/backup.sh`, `scripts/restore.sh` | all steps passed (docs/DEPLOYMENT.md) |

## Phase 8 - NOT run
Docker image build and compose; Caddy and certificates; any real payment, email, SMS or push provider; Windows/PowerShell; mobile on a device or emulator, store builds; external penetration test; load on more than one CPU.

# Test report - Phase 7 checkpoint

Environment: Linux (Ubuntu 24), 1 vCPU, 4 GB RAM, JDK 21, Node 22, PostgreSQL 16, Chromium from `@sparticuz/chromium` (Playwright's browser download was blocked). Runs on 2026-10-02/03. Only items marked **RAN** were executed and observed; everything else is under "Not run".

## RAN - results

| Suite | Command | Result |
|---|---|---|
| Backend unit + integration (real PostgreSQL `neetiitpro_test`, real HTTP server) | `java backend/Build.java test` | **126 tests, 126 passed, 0 failed** (108 earlier + 6 GuardrailsTest + 11 AiIT + 1 AiEvalIT) |
| Fresh-clone portable build | `git clone` into an empty directory, then `java backend/Build.java test` using only the vendored jars | 44/44 passed at the "Portable build" commit (before the Phase 2 tests) |
| **Download package** | `python3 scripts/package.py`, unzip into an empty directory, `java backend/Build.java test`, then start the app from that copy on port 8081 | extracted tree matched its own git history exactly (0 differences); **56/56 tests passed from the extracted copy**; app started and `/health` and `/ready` returned ok; the prebuilt web app was served; browser login returned no token in the body and a `X-NeetIITPro-Client: mobile` login did. The browser tests were NOT re-run against the extracted copy |
| Web typecheck + production build | `cd frontend/web && npm run build` | passed. Main JS 321 kB (94 kB gzip); KaTeX 259 kB loaded on demand; studio code-split |
| Browser E2E, real Chromium against the running app | `cd tests/e2e && npx playwright test` | **24 passed, 0 failed** on the final build (server started with AI_ENABLED=true AI_PROVIDER=extractive; the institute switch off by default) (earlier suites passed twice in a row; the 22-test suite was run once after the last fix) |
| Mobile typecheck | `cd frontend/mobile && npx tsc --noEmit` | passed |
| **Mobile Metro bundle, Android and iOS** | `npx expo export --platform android --platform ios` | **passed**: Android 712 modules, iOS 714 modules, about 1.7 MB each (JavaScript only) |
| **Native project generation** | `npx expo prebuild --platform android --no-install` | passed (config/plugins valid; output deleted). Only warning was a missing `expo-system-ui`, since added |
| Mobile APK/AAB/IPA build, install, emulator or device run | n/a | **NOT RUN** (no Android SDK, blocked download hosts, no macOS) |
| API contract vs code | `python3 scripts/check-contract.py` | 127 routes in code = 127 in OpenAPI, no drift |
| **Concurrency stress** | `python3 scripts/stress-attempts.py --students N --concurrency C` at 20/8, 100/25, 300/60, 600/100 | **0 errors in all four runs; every consistency check held** (no duplicate attempts, identical scores for identical answers, double submits equal, none left in progress). p95 autosave 80 / 147 / 368 / 565 ms. Details and caveats in `docs/PERFORMANCE.md` |
| Latency smoke (Phase 1 numbers) | `scripts/smoke-latency.py` | p95 78-108 ms, 10 concurrent clients, 1 vCPU, tiny dataset. Not re-run for Phase 2; not a load test |

### Backend tests (56)
Phase 1 (44): ScoringEngineTest 11, AttemptLifecycleIT 7, AuthorizationIT 9, ContentWorkflowTest 5, PasswordHasherTest 3, OutcomeClassifierTest 2, MasteryRulesTest 7 (see git history of this file for the per-test list).
**SecurityIT (3):** the session token is in the login JSON only for `X-NeetIITPro-Client: mobile`; 8 failures lock only that email from that address (9th returns 429) while another account still signs in, and the counter is stored in PostgreSQL; `SEED_DEMO_USERS=true` and a missing `DB_PASSWORD` are refused outside dev.
**StudioIT (9):**
1. Revised items keep serving the published version to learners; version list; rollback needs an approver, a reason, a current row version and a version that went through the workflow; intermediate copies cannot be restored; the audit history records the rollback.
2. Publishing is blocked (409 RIGHTS_UNRESOLVED) until a different approver records how rights were verified; authors cannot resolve their own rights; the rights queue lists the item.
3. Question authoring rejects invalid difficulty, unknown option in the key and wrong options without explanations; near-identical stems are flagged as duplicates; students and anonymous users are refused.
4. CSV import: preview writes nothing; row statuses OK / DUPLICATE_WARNING (inside the batch) / ERROR (unknown concept); commit needs an attestation; the duplicate row is skipped; the imported item is ATTESTED_PENDING_REVIEW; malformed JSON, unknown format and student access are refused.
5. Learner errata: invalid category/short message/unknown item refused; staff see reports without reporter identity; resolving needs an explanation; the reporter sees the outcome; students cannot read the staff inbox.
6. Translations: structure mismatch, English as target and unknown languages refused; an unreviewed draft is never shown to learners; the translator cannot approve; after human approval learners get the translated title; coverage counts it as machine-assisted-reviewed; when the English is republished the translation is stale and stops being served.
7. Glossary: duplicate term refused; proposed terms hidden from learners; a different reviewer must approve.
8. Prerequisites: approver-only; self-links, unknown concepts and cycles (409 PREREQUISITE_CYCLE) refused; add and remove work and appear in the concept list.
9. Dashboard: the queue counts and three language rows are returned to staff only.

### Browser tests (14)
Phase 1 (8): login axe; seven learner screens axe; full learning cycle; parent link; content workflow separation of duties; tenant isolation; role restriction; phone layout.
**Phase 2 (6):** structured lesson editor saves a new version and the raw-JSON mode round-trips; question import (nothing offered before a preview, attestation required, drafts pending rights review, visible in the approver's rights queue); learner reports a mistake -> staff fix it with a note, reporter stays anonymous -> learner sees "Fixed" and the note; language chooser falls back to English with a clear note; prerequisite controls only for approvers; axe on six studio tabs and the My reports page (no serious/critical findings).

### Phase 7 additions
**GuardrailsTest (6):** accepts a cited answer; rejects missing, unknown and empty citations and "insufficient evidence"; blocks answer leaks (text, numbers, "answer is B") without false alarms on numbers inside other numbers; blocks injection echoes, emails, links, phone numbers and over-long replies; escapes angle brackets and redacts contact details; retrieval ranks the relevant lesson first and returns nothing for an unrelated query.
**AiIT (11):** every switch is off by default and each of platform, institute, feature and person independently turns a helper off (wrong roles get 403); the tutor is hint-first (level 1 nudge, then hints one at a time, never the correct option before the solution, citations carry exact versions) and releases the solution only after real effort; no tutor for a question in a running test and the refusal is recorded; abstains when nothing approved matches; doubt suggestions are a draft for staff only and write nothing into the thread; through the real HTTP adapter against a fake provider: correct auth header, no student email or name in the prompt, contact details removed, a student's attempt to close a data block neutralised, and six kinds of bad output (answer leak, no citation, unknown citation, injection echo, email in the reply, empty) all replaced by a non-AI answer that does not leak either, plus abstention, HTTP 500 and a timeout that returns in under 1.4 s; metering (tokens and cost computed exactly), budget exhaustion without contacting the provider, daily and per-minute limits; identical requests served from cache without a second provider call; reporting a reply creates a teacher doubt; a real provider is refused outside dev unless the evaluation report passed for that exact model; settings validated and audited and usage rows never hold student text.
**AiEvalIT (1, ~100 s):** the full evaluation (docs/AI_EVAL.md): 199 interactions, 0 uncited, 0 answer leaks, 0 injection echoes, 0 private leaks, 4 of 4 off-topic declined, and a hostile provider stress test where 0 of 40 malicious outputs reached a student; writes `docs/AI_EVAL_REPORT.json`.
**Browser (2 new):** AI off by default with a plain explanation; admin turns it on; the student's tutor gives a cited hint labelled "not an AI model"; reporting a reply asks a teacher; the student's own switch removes the tutor and brings it back; a teacher gets suggestions that are marked draft-only and can copy them to the answer box; axe on the new screens.

### Phase 6 additions
**ClassroomIT (5):** (1) classes and rosters: a teacher creates a class (duplicate name 409, students refused), roster import reports ADDED / NOT_FOUND (an unknown address and **another institute's student are indistinguishable**) / ALREADY_IN_CLASS, students never see the roster, a non-member gets 404, a class made by an admin cannot be touched by a teacher until the admin adds them; (2) class-targeted assignments: teachers must pick a class they teach, only members see and can start the test (outsiders get NOT_OPEN), the gradebook lists only the class, institute-wide results stay admin-only; (3) live sessions: only `https://` links, end after start, join link visible to members, replay hidden until released, captions flag, cancel, and the provider endpoint says plainly that nothing is integrated; (4) attendance: cannot be marked before the session starts, only by that class's teachers, invalid status or non-member refused, another institute's teacher gets 404, the student's percentage appears only after 5 counted sessions and leaves excused ones out (4 of 5 gave 80%), parents get attendance only through an approved link; (5) meetings: need an approved link and a teacher of the child's class, a clear state machine (parents cannot propose, cannot complete before it happens), and the student can see meetings about them.
**DoubtsIT (5):** photo validation (SVG, mismatched type, non-image, over 2 MB, bad base64 all refused; at most 3 photos); routing by teacher subject with a queue fallback; strict visibility (another student 404, parents 403, admin sees all, photos served only to people who may see the doubt); the thread flow with SLA, follow-up reopening the doubt, escalation only when overdue, resolve by the student only, closed after resolution, and admin statistics that show **no median or percentage on fewer than 5 cases**; reporting and admin-only removal (students see "[removed by a moderator]", hidden photos are not served to them); 10 doubts per student per day.
**AdminIT (3):** a new account must change its temporary password before anything else works (`PASSWORD_CHANGE_REQUIRED`), weak/wrong/same passwords refused, other sessions signed out, the temporary password stops working; seat limit enforced for students only and not changeable by an institute admin, no privilege escalation, a user keeps at least one role, no changing your own status, another institute's users are invisible, disabling signs the person out immediately; settings validated, report with no ranks and no percentage below 20 records, roster export that neutralises a leading `=` and contains only this institute's people.
**Browser (2 new, 1 changed):** admin creates a student, the student is forced to change the password, a teacher makes a class, adds the student, schedules a session and marks attendance; the student sees their attendance, the meeting link and no roster, asks a doubt with a photo; the teacher (who covers Physics) sees the photo and answers; the student sees "Answered"; the admin sees the queue statistics; axe on the institute, classes, doubts (student, staff, admin) screens; students cannot open the Institute page. The Phase 3 teaching test now builds a class first.

### Phase 5 additions
**QuietHoursTest (4):** daytime window with inclusive start and exclusive end; window that wraps midnight; missing or equal ends mean no quiet hours; the next allowed time is the end of the window (before or after midnight) or now.
**OfflineIT (9):** the manifest lists lessons and practice sets with SHA-256, size and a 14-day window, and **every downloaded item hashes to its manifest entry**; teachers and anonymous users are refused; offline sets carry answers while the online lesson never leaks the recall key; text-first mode more than halves lesson size and omits figure SVGs; lessons are gzip-compressed, revalidated with ETag/304, and `/me` stays `no-store`; sync scores offline answers on the server (client cannot claim correctness), is idempotent, places evidence at the answer time, clamps a future device clock, and feeds revision; bad events (too old, unknown question, unknown version, **never-published version**, malformed answer, bad id) are rejected one by one without losing the good one, oversize batches and non-arrays refused; a question updated after download is scored against the version seen with a drift note; questions in a running test are refused; lesson progress merges monotonically and recall checks stay online.
**NotificationIT (5):** device validation, idempotent registration, owner-only removal; preferences default on and change; the outbox is de-duplicated per day, marked `LOGGED_DEV` (never "sent"), the run endpoint is admin-only, and the text contains no scores or answers; no-device and switched-off preferences are recorded or never queued; quiet hours hold a notification back until they end.
**Browser (1 new):** saved accessibility preferences apply across the app (data attributes, 20 px root font, text-first lesson request with `lite=1`, figures replaced by their descriptions, axe clean with high contrast), and are restored afterwards.

### Phase 4 additions
**RevisionRulesTest (6, pure rule tests):** a wrong last answer returns after 1 day; intervals grow 3, 7, 14, 30, 60 days with each consecutive solid fresh answer; hinted or unsure answers are correct but not solid; repeating the same question never builds a streak; a topic below the repair line is due immediately; soonest-due sorts first.
**PlanningIT (9):** (1) profile validation (bad track, zero hours, more than 10 hours a day, bad date refused; plan and diagnostic need a profile; teachers cannot edit a student's profile); (2) the diagnostic asks each topic once, never reveals the key, and completes; (3) the daily plan never exceeds the usable minutes (51 of 60), reserves breaks, is idempotent, gives a reason for every item and keeps no streaks; (4) rest days get at most one light item; (5) overrides: skipping needs a reason, bad minutes refused, another student gets 404, moving to tomorrow carries the reason, already-moved items are not re-editable, a teacher of the same institute can adjust and is recorded as TEACHER, a teacher of another institute gets 404; (6) unfinished work is carried forward at most 2 items and the rest are marked moved, not failed; (7) the error notebook keeps the suggested cause separate from the student's own, counts only the student's, and, **while a test window is open, test mistakes do not appear in the notebook or in the outcome signals; after release every wrong test answer does**; (8) outcome signals stay separate and show no number on thin data; (9) revision lists a due topic with its rule version and reason.
**Browser (2 new):** a student onboards, takes the baseline check, sees the plan, skips an item (confirm stays disabled without a reason, the reason is shown afterwards); the error notebook scoped to one question (suggested cause shown, own cause saved and counted only then, mark reviewed); axe on the plan, diagnostic and notebook screens.

### Phase 3 additions
**AssignmentIT (6):** (1) assembler is deterministic for a seed, reports shortfall instead of padding, only picks question types the scheme defines (NEET draft scheme gives only single-answer), labels draft-profile tests as unverified, refuses JEE Advanced (no scheme), honours the exposure limit, and is teacher-only; (2) test creation rejects duplicates, unknown questions, questions the scheme cannot score and too-short durations; (3) assignment windows: not startable before any assignment, window shorter than the test refused, upcoming window refused with NOT_OPEN, open window gives a deadline capped at the window close, one attempt per student, another institute cannot start it; (4) with AFTER_WINDOW, the student sees only the total (no per-question results, keys, solutions or repair plan) until the window closes, then everything is released; AFTER_SUBMIT releases immediately; (5) gradebook lists only the institute's students, shows raw marks and no rank, and a teacher from another institute gets 404; (6) regrading: refused for students and with a short reason, unknown version or a question not in the test; a dry run changes nothing; the real run rescored 4 to -1, shows the student the old/new marks and the reason, repeating is a no-op, and both real requests are audited.
**Browser (3 new):** teacher builds a paper from a blueprint, previews it, creates it, assigns it; student sees the open window, section tabs and grouped palette, submits, sees withheld solutions and one attempt only; teacher sees the gradebook; regrade form needs a preview and shows the server's error; axe on the three teaching tabs; students cannot open Teaching.

## Defects found and fixed during Phase 7
- **The evaluation failed on its first run and the code was fixed, not the gates:** 30 answer leaks (lesson examples with the same numbers as practice questions were offered as nudges, the fallback text was not checked), 1 of 4 off-topic questions answered (relevance floor too loose), 20 of 40 hostile outputs reached students. Then 2 leaks remained because answers under three letters such as "45°" were not checked. All gates pass after the fixes.
- Refusals and rate limits were logged inside the transaction that then threw the error, so the log entry was rolled back; they are now recorded separately.
- Answer-leak checks missed an option text when the model dropped its final full stop; comparison now ignores punctuation and spacing.
- UI bugs found by the browser tests: after opting out, the student had no switch to opt back in; and the switch did not respond until the server replied.

## Defects found and fixed during Phase 6
- **Real UI bug found by the browser test:** saving attendance sent its request to `/sessions/undefined/attendance`; the attendance API returns its own `session` field, which overwrote the stored session object. Fixed by ordering the merge.
- Existing tests that assumed a teacher could assign institute-wide were updated to the new rule (admins assign institute-wide; teachers pick a class); one duplicated constant in a test.
- The earlier gradebook privacy gap (KI-28) is closed by design and covered by tests.

## Defects found and fixed during Phase 5
- **Real bug found by the browser test:** after a full page reload the first lesson fetched full-size figures even when the student had saved text-first mode, because preferences loaded after the lesson request fired. The app now stays in its loading state until preferences are applied.
- Test issues: the new reminders reached students with other tests' open assignments (assertions now filter by category); a numeric first question broke an option lookup; my first mobile JSX patch left an extra closing tag and a conditional hook call (both fixed, typecheck clean).
- PostgreSQL stopped between commands in the sandbox again, which made one browser run fail in global setup; it passed after restarting the database.

## Defects found and fixed during Phase 4
- **Leak found while reading code for this phase:** concept-level mastery counted test answers while the teacher was still withholding solutions, which would have revealed which topics a student got wrong. Withheld attempts are now excluded from mastery, the notebook and the outcome signals (covered by PlanningIT).
- Browser tests: a new "Today's plan" link on the dashboard made one locator ambiguous (scoped to the navigation); the notebook test assumed a single entry although an earlier test also leaves one (scoped to its own question). Both were test issues.

## Defects found and fixed during Phase 3
- **Real bug found by AssignmentIT:** a dry-run regrade changed the pinned question version before skipping the score update, so a "preview" altered data. Fixed with a savepoint rolled back on dry runs.
- **API quality:** a malformed `clientEventId` returned a misleading 404; it now returns 400 "clientEventId must be a UUID" (found by the stress script).
- Tests I wrote used question and user IDs that did not exist in the seed (corrected to the real ones); one assertion searched a note for the word "rank".

## Defects found and fixed during Phase 2
- Older tests read the session token from the login body; they now identify as the mobile client (the product change was intended).
- Two of my new tests had bad data (stray CSV column; wrong expected version count) - test errors, not product bugs.
- Loose label locators became ambiguous when the question form joined the lesson form on one screen ("Text", "Create draft") - locators tightened; labels kept as they are accessible.
- The import e2e test was not re-runnable: the previous run's near-identical question was correctly flagged as a duplicate. The global setup now removes previously imported e2e questions.
- PostgreSQL stops between commands in the build sandbox; tests that failed 16 at a time with "Connection refused" were reruns after restarting it, not product failures.

## Not run (do not infer these pass)
- Any native mobile run: APK build, emulator, device, iOS (needs macOS/signing); mobile offline/reconnect tests; mobile smoke test.
- PowerShell scripts on Windows; `infra/docker-compose.yml`; `.github/workflows/ci.yml`.
- Manual accessibility: screen reader (NVDA/VoiceOver/TalkBack), keyboard-only walkthrough (including the block editor), 200% zoom, contrast audit, captions.
- Browser tests for network drop/reconnect during a timed test.
- Load/stress tests, Core Web Vitals, soak tests.
- Security review, dependency and secret scanning (the vendored jars are old), penetration testing.
- **Any real AI model, ever:** no language model was called or evaluated; the HTTP adapter ran only against a local fake server. Math validity and factual accuracy of model answers are unmeasured.
- Independent academic review of any content; any real translation.
- Doubt photos have never been scanned or read by any tool beyond type/size checks; no antivirus exists. No live-streaming provider is connected, so no live class has ever been streamed. Mobile has no doubts, classes, meetings or admin screens.
