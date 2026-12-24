# Known issues and limitations (current: coding complete)

## Content and curriculum (not software bugs; they gate any launch)
- All lessons (4 demo lessons plus 95 chapter-notes pages added in update 11), questions (40), figures (8) and the practice test are **original content written by an AI agent; no subject expert has reviewed them**. They are labelled in the UI and database and must not be used as certified teaching or exam material.
- Official syllabus maps are **complete but unverified** (update 11): every unit, chapter and topic of NEET-UG 2026, JEE Main 2026 and JEE Advanced 2026 is in the seed as `EXTRACTED_PENDING_REVIEW`; 0 nodes human-verified. Topic wording is paraphrased, not copied; the 2027 NEET and JEE Advanced syllabi are not published yet and the JEE Main 2027 PDF was not downloaded (reported unchanged).
- The three exam profiles are `DRAFT`. NEET and JEE Main values come from the official 2026 bulletin text but have no human reviewer and no SHA-256 (the PDFs could not be downloaded in the build sandbox). JEE Advanced has no scoring scheme. 2027 bulletins are unpublished; 2026 rules carry a visible year label.
- Question keys were checked only by the seed validator and by hand-computation in the lesson text, not by an independent subject reviewer.

## Software
- **KI-01 Framework:** RESOLVED in update 8: the web layer is Spring Boot 4 / Spring MVC (ADR-010). Spring Security and Spring Data are not used.
- **KI-05 No MFA, account recovery, email verification or password reset** (Phase 8).
- **KI-06 No CSRF token;** protection relies on `SameSite=Strict`, JSON-only content type, and bearer tokens. Review in Phase 8.
- **KI-07 Planner/diagnostic/revision scheduling absent;** the dashboard says so. Teacher classes, gradebook, doubts and institute reports are absent (Phases 4 and 6).
- **KI-08 Results omit** time distribution, confidence calibration and error-cause classification (Phase 3/4). No ranks or percentiles are shown - by design.
- **KI-10 Mobile:** Metro Android bundle and TypeScript check only. No APK, emulator or device run; no iOS verification; equations show as plain text; no offline mode; palette duplicated rather than shared from a tokens package.
- **KI-11 Accessibility:** automated axe checks clean on 7 screens. **No manual screen-reader, keyboard-only, zoom or colour-contrast audit** has been done; WCAG 2.2 AA is a target, not a claim.
- **KI-12 PowerShell scripts** were never executed. `start.ps1` does not yet copy the build like `start.sh` does.
- **KI-13 Performance:** one smoke run on 1 vCPU (p95 78-108 ms at 10 concurrent clients, tiny dataset). No load test, no capacity claim.
- **KI-14 CI never executed:** `.github/workflows/ci.yml` and `infra/docker-compose.yml` are written but were not run (no CI service or Docker in the build sandbox). Lint is limited to `tsc`. No dependency or secret scanning has run. `npm audit` for `frontend/mobile` reports 12 transitive findings in Expo tooling (8 moderate, 4 high); not upgraded away from SDK-compatible versions.
- **KI-15 Editor:** the studio creates single-text-section drafts only; no rollback UI, errata, imports, rights queue (Phase 2).
- **KI-16 Backups** are logical dumps with no retention, encryption or schedule; recovery objectives are undefined.
- **KI-17 Container note:** in the build sandbox PostgreSQL stops between sessions; restart with `pg_ctlcluster 16 main start`.

## Added in Phase 2
- **KI-18 Vendored libraries are old:** `backend/libs` holds the Ubuntu-packaged HikariCP 2.7.9, Jackson 2.14.x, SLF4J 1.7.32 (see THIRD_PARTY_LICENSES.md). They may carry known vulnerabilities; no scanner has been run. Upgrade when Maven Central is reachable (ADR-001 exit).
- **KI-19 Spring Boot still not adopted:** RESOLVED in update 8 (ADR-010), with typed API clients generated from the OpenAPI file (bodies untyped, see KI-111).
- **KI-20 Versions per save:** every save of a lesson or question creates a new version, and "Start a revision" first copies the published version, so history contains intermediate copies. They are marked as never published and cannot be restored.
- **KI-21 Duplicate detection** is a word-overlap (Jaccard >= 0.75) linear scan over the visible questions. It catches near-identical wording only, not paraphrases, and will need an index beyond a few thousand questions.
- **KI-22 Import** supports questions only (CSV/JSON, max 500 rows and 1 MB per request, pasted text). No Markdown/PDF/OCR, lesson or media import. Imported items are never auto-published and need a rights decision by an approver other than the importer.
- **KI-23 Translations** are edited as structure-locked JSON (no side-by-side editor), cover lessons only (not questions or UI text), and no real translation has been written; coverage for Hindi and Telugu is therefore 0. The structure check guarantees the translation cannot change the answer key, figures or block layout, not that the language is correct.
- **KI-24 Login throttling keys on the direct peer address.** Behind a reverse proxy every user would share one address and could trip the 40-failures-per-address ceiling; trusted-proxy handling is a Phase 8 item.
- **KI-25 Errata inbox** has no abuse moderation, bulk tools or SLA timers; the reporter's identity is stored (for the reporter's own view) but is never returned to content staff.
- **KI-26 Studio accessibility** has had the same automated axe scan as other screens (no serious/critical findings on 6 tabs) but no manual screen-reader or keyboard-only review; the block editor (reorder and delete buttons) especially needs that review.
- **KI-27 Symbolic/unit validation, source-change monitoring (CUR-07), asset/media management and verified syllabus extraction are not built** (see FEATURE_MATRIX). The last needs human-verified PDFs.

## Added in Phase 3
- **KI-28 (resolved in Phase 6):** assignments are now class-targeted; teachers must choose a class they teach and see only that class; institute-wide assignments and their gradebook are admin-only.
- **KI-29 Regrading scope:** only "rescore against a corrected version of the same question type". No dropped-question or multiple-correct policies from the bulletins; attempts still in progress are untouched; one question per request.
- **KI-30 Verified exam profiles not available:** the three profiles are drafts, JEE Advanced has no scheme, so no official simulation, JEE Advanced paired papers or OMR/printable papers exist. Tests built from draft profiles are labelled unverified.
- **KI-31 Window times** are entered in the teacher's device time zone and displayed in IST; there is no per-student accommodation (extra time) yet.
- **KI-32 Delayed solutions hide the repair plan too:** until a window closes students see only their total. That is deliberate (to avoid leaking the paper) but means no learning feedback during the window.
- **KI-33 Assembler** loads all visible questions per request and picks greedily; fine for thousands of questions, not for very large banks, and it cannot yet keep linked passage questions together.
- **KI-34 Load evidence is limited** (see docs/PERFORMANCE.md): one shared vCPU, synthetic back-to-back load, tiny dataset. The 500 ms p95 budget was exceeded at 100 concurrent virtual students.
- **KI-35 Malformed IDs** in some endpoints still return a generic 404 ("Resource not found") instead of a 400 with a clear message; `clientEventId` was fixed, other path/body UUIDs were not audited.
- **KI-36 Timed-test UI not browser-tested under network loss** (retry loop covered only by backend tests).

## Added in Phase 4
- **KI-37 (partly resolved in Phase 5):** saved accessibility preferences are now applied on the web (browser-tested) and text-first/high-contrast on mobile; quiet hours are used by the notification outbox. Still open: mobile larger text is the system font size only, and quiet hours matter only once a real push adapter exists.
- **KI-38 The planner is a day planner, not a calendar:** no time-of-day blocks, no school or coaching timetable, plans are created on the day (the week view shows only days already planned), completion is marked by the student rather than detected, and the rest-day rule is simply "days after your study-day count, counted from Monday".
- **KI-39 The rules are transparent heuristics, not validated models:** revision intervals (1, 3, 7, 14, 30, 60 days), the 15% break reserve, the carry-over limit of 2 and the 60% lighter day have not been tested against real learner outcomes. They are versioned (`planner-rules-v1`, `revision-rules-v1`, `mastery-rules-v1`) so they can be changed with evidence.
- **KI-40 The baseline diagnostic is thin:** one medium-difficulty question per topic is a starting hint, and with demo content it covers only the handful of demo topics, so plans are short.
- **KI-41 Outcome signals are descriptive:** nothing was validated against exam results; they need minimum amounts of data before a number is shown, and a change in them does not prove the platform caused it.
- **KI-42 Error notebook:** only the student classifies causes (no teacher classification, no teacher or parent view of the notebook); entries from tests appear only after solutions are released. A deleted or superseded question version is shown from the version the student actually saw.
- **KI-43 Not built in Phase 4:** parent weekly reports (PAR-02), teacher remediation assignments and class misconception heatmaps (need classes, Phase 6), mobile screens for planning, flashcard scheduling, learning-outcome studies and pilots.

## Added in Phase 5
- **KI-44 No native build or device verification:** no Android SDK, emulator, Xcode or signing here. Mobile is typechecked and Metro-bundled for Android and iOS and an Android project was generated; the APK/IPA were never built, nothing was installed or run, and the offline client (hash check, queue, sync) has never executed on a phone. Only its server half is tested.
- **KI-45 Push is not delivered:** the only adapter logs. There is no Firebase/APNs adapter, no `expo-notifications`, no scheduler, no email/SMS (docs/NOTIFICATIONS.md).
- **KI-46 Offline answers ship with the questions:** offline practice sets include answer keys and solutions so practice works offline. Expiry (14 days) is enforced by the app, not by the server, and offers no protection against a determined user; tests are excluded entirely.
- **KI-47 Mobile gaps:** no tests, onboarding/profile editing, equations rendering (plain text), flashcards, skip/move plan overrides, progress signals, family, studio or teaching; no mobile automated tests; no accessibility check with TalkBack/VoiceOver.
- **KI-48 Offline limits:** AsyncStorage (not for large media), no storage-management screen, no background sync, entitlement is time-only, manifest built on request (no caching).
- **KI-49 Compression and caching trade-offs:** gzip is applied to all JSON over 1 KB (acceptable here because session tokens are not in web response bodies, but revisit with TLS before production); ETag revalidation is limited to lessons and offline items.
- **KI-50 Login on mobile still sends the token in the JSON body by design** (needed for secure-store); it is only returned to clients that send `X-NeetIITPro-Client: mobile`, which any script can also do, so the token is protected by the credentials, not by that header.

## Added in Phase 7 (optional AI)
- **KI-65 No real AI model has ever been called or evaluated.** The HTTP adapter speaks the common chat-completions format and was tested only against a local fake server; a vendor with a different protocol needs another adapter. The rule-based adapter is not a language model. Anything said about AI quality is therefore untested.
- **KI-66 Guardrails are heuristic.** They block replies that state the answer text or number (punctuation ignored), uncited or wrongly cited replies, echoed injection phrases, contact details and links. A model that explains the answer in different words, or an injection that works without those phrases, could pass. Short numeric answers can cause false positives, which only means a plain non-AI hint is shown.
- **KI-67 Retrieval is keyword scoring over published lessons only** (4 demo lessons), English only, with no vector search and no use of question text beyond the stem. Replies are as good as the approved content.
- **KI-68 Not built:** photo-doubt assistance (needs OCR), language help, authoring drafts, parent-facing AI.
- **KI-69 Cost control is an estimate before the call and the provider's token counts after it, in an abstract cost unit; there is no per-person money cap beyond request counts.**
- **KI-70 Retention is undefined:** AI interactions and cached replies are stored (redacted student text is not stored as such, but replies are) and nothing deletes them yet; admins see counts only, not text.
- **KI-71 Tutor levels follow how many times a student asked in 24 hours,** so asking repeatedly reaches the solution sooner by design; hints and solutions are approved material the student could also open.
- **KI-72 Legal and policy review for sending minors' question text to an external service has not been done.** Do not enable a real provider before it has.
- **KI-73 The evaluation measures safety and grounding, not teaching quality.** Math validity and factual accuracy need a real model plus subject-expert review of a sample.

## Launcher and rename
- **KI-60 Windows wrappers unverified:** `START.cmd`, `scripts/*.ps1` and the Windows branches of `scripts/run.mjs` (npm via shell, `taskkill`, opening the browser) have not been run on Windows. If the launcher fails there, send the printed message.
- **KI-64 Windows time-zone name (fixed):** Windows Java reports India time as `Asia/Calcutta`; the JDBC driver sent that to PostgreSQL 16, which refused it ("invalid value for parameter TimeZone"). The app, database helper, launcher and test runner now force the JVM default zone to UTC (times are stored in UTC and India time is always applied explicitly). Reproduced and verified here with a Calcutta-zone JVM.
- **KI-61 The launcher needs Node.js 20+ and a JDK 21 on the PATH,** and either PostgreSQL 16 or Docker; it does not install them.
- **KI-62 With your own PostgreSQL (not Docker) the launcher may ask for the administrator password once** (masked input, empty refused) or read `PG_ADMIN_PASSWORD`; it goes to the helper through environment variables and is never stored. The masked prompt was tested in a Linux terminal only. Scenarios tested: old `.env`, Docker-style superuser with a missing database, and no role at all with empty/wrong/correct passwords typed.
- **KI-63 Rename side effects:** databases and dumps made before the rename (under the previous name) are not reused; the mobile application id changed, so any earlier development build is a different app.

## Added in Phase 8
- **KI-74 Payments are a sandbox:** no real provider adapter; outside dev checkout is off (`PAYMENT_PROVIDER=none`) and also refused until tax set-up and each plan's price are confirmed on the Platform page. The shipped prices are placeholders; no auto-renewal; institute seat licences are not billed.
- **KI-75 No real email:** reset links and security alerts are recorded in `email_outbox` by a development adapter; nothing is delivered. Production password reset therefore does not work until an email adapter exists.
- **KI-76 Privacy needs legal review:** the mechanisms exist (consents with published notice versions, guardian consent enforced for minors where the policy is on, export, erasure, retention), but the rules, texts and retention periods must come from a lawyer (docs/LEGAL_REVIEW_PACK.md). The retention job is manual.
- ~~KI-77 Teachers not required to use two-step sign-in~~ **Resolved** (owner decision): teachers are required too.
- **KI-78 Production files never run:** `infra/prod/` Dockerfile, compose and Caddyfile were written but not built or started (no Docker in the build sandbox).
- **KI-79 Code rollback to Phase 7 drops MFA enforcement** while rolled back (the older build has no such check).
- **KI-80 Sandbox payment buttons work only in dev;** staging rehearsals must send signed webhooks.
- **KI-81 Mobile:** no plans, account/privacy, deletion or MFA set-up screens (the app says to set up MFA on the website); app stores require an in-app deletion path before release (docs/APP_STORE.md).
- ~~KI-82 Admission notices not built~~ **Resolved:** built (NoticesIT, e2e). The notices themselves must still be written and checked by people; none exist.
- **KI-83 Checkout latency under contention:** p95 2.4 s with 150 simultaneous checkouts on one CPU in the stress test (identical retries queue by design).
- **KI-84 `/system` still reports `aiEnabled: false` and the web sidebar says "AI features: off" regardless of the AI settings** (pre-existing since Phase 7; noticed in Phase 8, not changed).
- **KI-85 Guardian page not browser-tested:** the dev server runs with the guardian policy off, so the "a parent or guardian needs to agree first" page (web and mobile) was never exercised in a browser or on a phone; the server rule is tested (LegalIT).
- **KI-86 Invoice numbering uses the calendar year** in `NP-YYYY-NNNNNN` from one running sequence; a financial-year series may be required (question T5 in LEGAL_REVIEW_PACK). Partial refunds and their credit notes are not supported.
- **KI-87 Place of supply** is the state the buyer picks at checkout, else the supplier's state; no address is collected. To be confirmed by the CA.
- **KI-88 Admission notices are platform-wide only:** institutes cannot post their own; no notification when a notice is published; no Hindi/Telugu versions.
- **KI-89 Students' dates of birth** can only be entered one at a time by the institute admin (no import); without one a student counts as a minor where the guardian policy is on.
- **Resolved in Phase 8:** KI-54 (mobile now handles the forced password change); KI-53 partly (forgotten-password recovery and MFA now exist; email delivery still missing, see KI-75).

## Added in Phase 6
- **KI-51 Doubt photos are not scanned or read:** only type, size and count are validated; no antivirus, no OCR or handwriting review. Photos live in the database (`bytea`), which will not scale to heavy use. Institute admins can read every doubt and photo of their institute and no retention or deletion rule exists (a policy decision, see docs/INSTITUTION.md).
- **KI-52 No live-streaming provider:** only a manual meeting link; no recording, captions generation or automatic attendance.
- **KI-53 Accounts:** temporary passwords are shown once to the admin (no email delivery); no forgotten-password recovery, MFA or SSO; no bulk user import; the saved institute title and brand colour are not applied in the UI; there is no screen for the platform administrator to set seat limits (the API only changes the caller's own institute).
- **KI-54 Mobile does not handle `PASSWORD_CHANGE_REQUIRED`:** a temporary-password account signing in on the phone would see a generic error until the password is changed on the web.
- **KI-55 Regrading is not class-scoped:** any teacher or admin of an institute can regrade a test's attempts across the whole institute.
- **KI-56 Meetings:** a parent must type the child's and teacher's IDs (no directory); no calendar invite, notification or meeting link.
- **KI-57 Class lifecycle gaps:** no archive or term roll-over UI, removing a student keeps their earlier results, and a student in several classes sees each assignment once per class they belong to.
- **KI-58 Doubts routing is simple:** least-loaded teacher of the subject, no working-hours, leave or hand-over handling, no notification when a doubt is answered.

## Resolved in Phase 2
KI-02 (token no longer in JSON for browsers), KI-03 (database-backed failure-only throttling), KI-04 (startup refuses SEED_DEMO_USERS outside dev), KI-09 (main bundle 321 kB / 94 kB gzip; KaTeX and studio load on demand).


## Completion work (Phase 10): open items
- **KI-83 Real providers never used for real.** SMTP email, Expo push, the JSON SMS gateway, Razorpay Payment Links and Jitsi rooms were tested only against fake local servers (or not at all, for Jitsi). Each needs the owner's account, credentials and approval, then a supervised first use. Until `EMAIL_PROVIDER=smtp` is set, password-reset emails are not delivered.
- **KI-84 Mobile push never ran on a phone.** The app registers its Expo token only on a real device and only when the build has an EAS project id (`expo.extra.eas.projectId` in app.json, not set). Nothing about the mobile app has been run on a device.
- **KI-85 Interface translation covers menus and buttons only.** Page text stays English; no Hindi or Telugu interface string has been written or approved yet, so the language choice currently changes nothing visible.
- **KI-86 Time per question is an estimate** from when answers were saved (time spent reading an unsaved question is credited to the next saved one); the scorecard says so. Paper (OMR) attempts have no timing.
- **KI-87 Teacher groups do not target work.** Groups organise students but assignments go to whole classes; remedial assignments are not generated.
- **KI-88 Erasing an account deletes that person's community posts, including other people's replies to them.** Their own replies elsewhere are deleted too. Decide with the privacy review whether posts should be anonymised instead.
- **KI-89 Imports:** Markdown lesson import is a preview only (copy into a new lesson); PDF and OCR import are not built.
- **KI-90 No antivirus scanning** of uploaded media or doubt photos; files are accepted by their real type (sniffed), size and rights note only.
- **KI-91 npm audit (mobile):** advisories for `cross-spawn` 7.0.6 (via Expo's build tools) and `css-what` 6.2.2 (via react-native-svg). Both were present before this work and are build-time or SVG-parsing dependencies; the suggested fix is a forced breaking upgrade, so it was not applied. Re-check when upgrading Expo.
- **KI-92 Audit viewer:** "action starts with" treats `%` and `_` as wildcards (only within the admin's own scope).
- **KI-93 Uploads are held in memory** (up to 21.5 MB per request, base64 JSON); many large uploads at once use a lot of memory. A streaming upload would be better before heavy media authoring.
- **KI-94 Source monitor never fetched the real official sites** (blocked in the build sandbox). Some government sites refuse automated requests; a FAILED result then needs a person to check by hand.
- **KI-95 Cohort statistics need at least 10 submitted attempts** (by design), so small classes never see them; the effort board is institute-wide only.
- **KI-96 Phase 9 work was recreated** after the build environment was reset (same design, re-tested by QualityIT, LaunchIT, SyllabusIT and the Phase 9 browser spec in the final run). `docs/LAUNCH.md` was rewritten.
- **KI-97 Live classes with Jitsi:** rooms are unguessable links but have no lobby, password or moderator set by NEETIITPro; use the institute's own Jitsi server with its own security settings. Recording and captions depend on that server.
- **KI-98 Video hosts must be listed** in `MEDIA_ORIGINS`; lessons with videos from other hosts are refused when saved (otherwise the browser would refuse to play them).

## Resolved by the completion work
KI-59 (parents now have a weekly summary and attendance in it, limited by the student's sharing settings). Request bodies over the limit are now refused with 413 instead of being silently cut at 1 MB (found while adding uploads). Erasure and export now cover every table added since Phase 8.
- **KI-99 Malware scanning needs a ClamAV daemon** (`AV_PROVIDER=clamd`). Without one, uploads are type-checked and size-limited only and are marked NOT_SCANNED. The adapter was tested against a fake daemon, never a real ClamAV.
- **KI-100 PDF import reads text, not layout.** Equations, tables, figures and two-column papers come out as plain text in reading order and need a person to fix them; scanned pages need an OCR service (none configured; the adapter was tested against a fake). Drafts are never saved without the normal import preview and rights attestation.
- **KI-101 Mobile equations** cover a LaTeX subset (fractions, powers, roots, scripts, Greek letters, accents); anything else shows the plain reading. Rendering was not seen on a phone.
- **KI-102 Tests are still web-only**: the CBT changes (palette states, language switch, keypad, paired papers) are not on mobile.
- **KI-103 Translation needs translators:** every web page's text now comes from interface strings (update 8), but no Hindi or Telugu text has been written or reviewed, so every page still shows English. Server messages and a few lists defined in code stay English. Extracted strings are sometimes sentence fragments around numbers ("of", "done"), which translators must see in context on the page. Changing the menu language reloads the page area (unsaved form text is lost). The mobile app's own text is English only.
- **KI-104 Calendar times are suggestions in IST** from the student's own study hours and timetable (default 17:00-21:30 when none are set). The .ics export holds titles only; it is not updated automatically, so re-download it after changes.
- **KI-105 Background sync depends on the phone:** Android and iOS decide when (and whether) background tasks run; iOS often runs them only overnight. Never tested on a device.
- **KI-106 Email verification needs real email** to be useful (SMTP adapter, tested against a fake only). Accounts created before update 7 start as unconfirmed, so emailed reminders stop until each person confirms; push and in-app notices are unaffected.
- **KI-107 AI drafts were never produced by a real model.** The rule-based adapter does not translate (it returns the English) and only writes a template question. Quality, cost and safety of a real model for translation and question writing are unknown until evaluated (docs/AI_EVAL.md).
- **KI-108 npm audit (mobile), re-checked 2026-12-24:** `npm audit --omit=dev` now reports 18 advisories (1 critical, 6 high, 11 moderate) in packages Expo 57 and react-native-svg pull in (node-forge, ws, semver, glob, minimatch, terser, uuid, zod, cross-spawn, css-what, domutils). The count is the same with and without update 7's two new packages (expo-background-task and expo-task-manager), so they added none. Most are in build and development tooling, not the app bundle; the suggested fix is `npm audit fix --force`, a breaking Expo downgrade, so it was not applied. Upgrade Expo when a release clears them, and re-check before any store build.
- **KI-109 Machine-read doubt photos** depend on an OCR service (none configured; tested against a fake). Handwriting, symbols and equations are often misread; the text is labelled and must be checked against the photo.
- **KI-110 AI language help is unreviewed text in front of students** (owner's decision, update 8). It is off by default, labelled, never during tests and never gives the answer early, but its translations and simplifications can be wrong; no real model has been evaluated for it.
- **KI-111 API bodies are not typed:** the generated client types every route and its path parameters, but request and response bodies stay `unknown` in and `any` out, because `openapi.json` has no schemas for them. Writing schemas for 347 routes (or generating them from the Java code) is the way to tighten this; nothing breaks without it.
- **KI-112 Scripts not run on Windows:** the `.cmd` files and the launcher's Windows paths (starting Docker Desktop, `taskkill`, `npm.cmd`) were not run on Windows; the PowerShell wrappers ran only under PowerShell 7 on Linux. The Docker stacks ran on stand-in base images, not the real ones from Docker Hub.
- **KI-113 docs/DEPLOYMENT.md is out of date:** an automatic safety check blocked the update. It still shows the manual `cp prod.env.example` steps and a `docker compose run` command for the first accounts that cannot work in production. Use `./scripts/start.sh production` and `node scripts/run.mjs create-admin production institute ...` (START_HERE.md, docs/RUNBOOK.md).
- **KI-114 Real AI services never called:** the Settings page lists models from OpenRouter, Google Gemini, Groq, OpenAI and Anthropic and tests a connection, but those hosts are blocked from the build machine. Model lists, the free-model choice and the test call ran only against a fake service. Free tiers have rate limits and may use what they receive for training (the page says so).
- **KI-115 Chapter notes are AI drafts:** the 95 notes pages were written with AI help and checked only by the author's own reading and by structural tests (SyllabusSeedTest). They have no worked examples, figures or practice questions yet. Biology notes follow the NCERT chapters; the official NEET text calls the frog "an insect", which the notes do not repeat.
- **KI-116 Content generator needs Python:** `scripts/gen-content.py` builds the syllabus and notes from `content/authoring`; SyllabusSeedTest runs its `--check` only where `python3` exists (it prints that it skipped otherwise, for example on Windows without Python).
- **KI-117 Restart-only settings:** apart from the AI settings, values changed on the Settings page apply after the next restart. A saved value that would stop the server is ignored at start-up (the server starts on the file's values and the page shows the problem).
- **KI-118 Phone app not redesigned yet:** the new look, the Settings page and the Syllabus page are on the website only.
