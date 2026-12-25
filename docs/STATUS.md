# STATUS - updates 7 to 11 (latest: update 11, redesign, settings page and complete syllabus)

**Tests on the final build of update 11 (fresh databases):** backend 267/267; browser 52/52; web typecheck; API contract 351/351; design tokens and generated content up to date. (Update 8 also ran: mobile equation parser 3/3, mobile typecheck, Android and iOS bundles; the phone app is not redesigned yet, so these were not re-run.) **Not run:** any phone, real AI, real email, ClamAV or OCR, screen readers. NEETIITPro is still **not ready to launch** for the reasons under "What only people, accounts or devices can do now".

## Learning engine, part 5 (27 Dec): all NEET chemistry units
- All 20 NEET chemistry units (physical, inorganic, organic, practical) now have a from-scratch lesson with flashcards and a question bank: 168 questions; every number in physical chemistry answers is recomputed by the build.
- Total now: 73 concept builders and 928 checked questions across physics, chemistry and biology; Find my gaps lists physics, then chemistry, then biology.
- AI-drafted (teacher review pending), like the physics and biology content.
- **Guide me** (practice): a step-by-step walk through any question that works without an AI provider: what the question tests (with the lesson section), the key idea and formula, the question's hints, and the traps it is built to catch, one step at a time; the solution appears only after an answer. Guide hints count as hints used. Not available inside a running test.
- Also fixed a timing race in a test (the scheduled attempt sweeper could finish an attempt before the test's own sweep call).
- Tests (fresh databases): backend 277/277 (AI evaluation gates pass over all 928 questions), browser 56/56, web typecheck, contract 359/359. Not tested: phone app, Windows, real AI.
- **Guardrail fix:** short formula answers with subscripts (such as O₂⁺) were not treated as answer text by the AI guardrail, so a hint could quote them; found by the evaluation gate on the new chemistry bank and fixed in the guardrail (unit test added).

## Learning engine, parts 2 and 3 (27 Dec): all of NEET physics and biology
- **Physics, complete:** every NEET physics unit (21 including Maths for Physics) has a from-scratch concept builder and a bank whose numbers are recomputed by the build: 391 questions.
- **Biology, complete:** all 32 NCERT chapters have an NCERT-line revision lesson (with flashcards) and a question bank: 369 questions. Before this, each biology chapter had only one question.
- **Total:** 760 checked questions in 53 builders; every question carries skills, and wrong options carry the misconception they show where one fits (a wrong tag would mislead the diagnosis, so many factual options carry none).
- **Practice feedback** now names the misconception behind a wrong choice, states the right idea, and links to the exact section; "Re-learn" opens the skill's section; the concept builder is offered before the chapter notes.
- **My growth** (`/growth`, and inside the parent's child view): strong skills and misconceptions now against four weeks ago, skills that became strong, misconceptions fixed, an 8-week trend, from her own answers only; practice minutes go to parents only if she shares study time.
- **Parent view** also shows the read-only fix-first list (when progress is shared).
- **Flashcards by subject** (Study tools): daily NCERT biology revision on its own, with reviews due per subject.
- **Find my gaps** lists physics first (Maths for Physics leads), then chemistry, mathematics, biology.
- All content is AI-drafted (labelled "teacher review pending"); a physics and a biology teacher should review it before it is relied on.
- Tests (fresh databases): backend 275/275 (AI evaluation gates pass over all 760 questions), browser 55/55, web typecheck, contract 358/358. Not tested: phone app (its packages are not installed in the build sandbox), Windows, real AI.

## Learning engine, part 1 (26 Dec): find the gaps, fix them, learn from mistakes
Built for one purpose: help a student who works hard but "doesn't get" physics find exactly what is missing and fix it.
- **Maths for Physics** (new foundation chapter): rearranging formulas, trigonometry, vectors, components, dot and cross products, graphs, differentiation, integration, approximations. Taught from zero with analogies, worked examples and common mistakes; 36 questions.
- **Kinematics, learn from scratch:** a concept-builder lesson (motion described, acceleration and its sign, graphs, the equations and where they come from, free fall, relative velocity, projectiles, circular motion, with the projectile simulation) and 40 questions.
- **Every question is tagged** with the skills it tests, and every wrong option with the misconception it reveals (25 skills and misconceptions so far). Every number in every answer key is recomputed by the build (`calc:` lines); a wrong key, a wrong value or a wrong option equal to the answer stops the build.
- **Find my gaps:** a short check per chapter (questions spread over all skills, "I don't know" allowed), then **My gaps**: misconceptions shown more than once first, then weak skills, each with the right idea, a link to the exact lesson section and skill-only practice. Fixed misconceptions disappear once the same questions are answered correctly.
- **Mistake journal** (the error notebook, now with more): one tap under a wrong answer names the cause; the journal shows open, logged this week, fixed this week, the pattern and what to do about it; **Redo my mistakes** serves open mistakes until each is answered correctly, which marks it fixed.
- Parents can see the diagnosis when the student shares progress (`/parent/children/{id}/diagnosis`).
- Also fixed: the AI switch on the dashboard flicked back for a moment after being turned on; free-text doubts that share only two everyday words with a lesson are no longer treated as on-topic.
- Tested: backend 273/273 (LearningEngineIT 4, SourceMonitorIT 2 new), browser 54/54 (learning-engine spec: full diagnostic run, gaps report, one-tap cause, journal, redo). Not yet done: the other physics chapters, chemistry and biology builders, the parent screen for the diagnosis, the step-by-step tutor mode.

## Fix (25 Dec): source monitor "Could not fetch"
- Two official documents had moved (HTTP 404): the NEET (UG) 2026 syllabus now points at the NTA-hosted copy of the same NMC notice, and the JEE (Advanced) 2026 brochure at `IBEnglish_2026_1.pdf`. The seed now updates a source's address in existing databases.
- The coaching site answered 503 to the monitor's robot name: requests now use ordinary browser headers (still naming the monitor), HTTP/1.1, and three tries for busy servers (429/502/503/504). Messages say what happened (moved, refused, busy) instead of `IllegalStateException`.
- Bug fixed: every restart wiped each source's fingerprint and a reviewer's verification, so the monitor kept reporting "First check" and could never report a change. Now they are kept unless the source moves to a new address.
- Tested: SourceMonitorIT (fake server: retry, 404, 403, browser headers; seed reload keeps and resets correctly); backend 269/269. Not tested: the real sites (blocked from the build machine).

## Fix (25 Dec): `stop` in development now stops the database container too
In development the app runs on the PC and only the database runs in Docker (`neetiitpro-db`, project `neetiitpro-dev`). `stop` used to stop only the app and said "not running" when the app had already exited, leaving the database container up. Now `stop` stops the app (also when the launcher's record of it is missing: it finds the NEETIITPro server on the dev port) and then the database container, keeping the data; `--keep-db` leaves the database running. Tested here on Linux with Docker (normal stop, lost record, `--keep-db`, only the database running); not run on Windows (the Windows lookup uses `netstat -ano`).

## Update 11: new look, Settings page, complete syllabus with chapter notes (built and tested locally)
- **New look (website):** the brand sheet you sent is now the design system: Royal Blue, Navy, Teal, Amber, Green and Red; Plus Jakarta Sans, Inter and STIX Two Math (bundled, no font CDN); a rebuilt SVG logo; sidebar app shell with grouped navigation and a top bar (search, language, notifications, profile). New public landing page; the sign-in page shows the demo accounts as boxes you click (development only). Student dashboard, lessons, practice and the test (CBT) screen were redesigned after your images (timer ring, lettered options, question palette). Parent, teacher and admin pages pick up the new look through the shared styles only.
- **Settings page** (platform admin, `/settings`): choose an AI service: OpenRouter, Google Gemini or Groq free tiers (the model list is read live from the service and a free model is pre-selected), or paid OpenAI, Anthropic or any compatible service. Test the connection, then "Save and use" switches the AI without a restart. Every other setting from the env files can be changed too, except the start-up essentials (database, encryption key, port, site address), which stay in the file. Keys are stored sealed and never shown again; every change is audited; restart-only settings say so; a saved value that would stop the server is ignored at start-up and the page shows why.
- **Complete syllabus:** every unit, chapter and topic of NEET-UG (20 Physics, 20 Chemistry, 10 Biology units, 32 Biology chapters), JEE Main (20/20/14 units) and JEE Advanced (all official headings), with a **notes page for each of the 95 chapters** (big idea, syllabus topics, key points, definitions, formulas, common mistakes, a check question, an exam tip and a recall question). New **Syllabus** page for students, parents and teachers: pick the exam and subject, open units, search topics, open the chapter notes, see what you have read.
- **Honest labels:** unit titles follow the official documents (NEET-UG 2026 from the NMC; JEE Main 2026, which news reports say is unchanged in the 2027 syllabus; JEE Advanced 2026). Topic wording is ours (paraphrased), and **the chapter notes were written with AI help (Claude) and are marked "Draft notes, review pending"** until a subject teacher approves them. No node is marked as verified.
- **Tested here:** backend 267/267 (new: SettingsIT, AiCatalogTest, SyllabusSeedTest, and a stricter offline test), browser 52/52 (new: settings and syllabus specs), upgrade of an existing database (old partial syllabus replaced, an imported 2027 map left alone). **Not tested:** any real AI service (OpenRouter, Gemini, Groq, OpenAI and Anthropic are blocked from the build machine, so model lists and test calls ran only against a fake service), Windows, the phone app (not redesigned yet), screen readers.

## Update 10: proper Docker names and automatic free ports (tested locally)
- **Names:** Docker shows **neetiitpro-dev**, **neetiitpro-staging** and **neetiitpro-prod** instead of the folder names "infra" and "prod". The first start after this update backs up the old database, removes the old containers and copies the old volumes into new ones; the old volumes stay until you delete them.
- **Busy ports are replaced by free ones:** the dev app (8080 -> next free, skipping 8081 and 8090), the dev database (5432 -> 5433 and up; a PostgreSQL installed on the computer without the NEETIITPro database no longer triggers a password question), staging (saved in `staging.env`) and Expo (8081). The choice is remembered, so status, stop, backup and the phone app follow it. Production needs 80 and 443 and says so when they are taken.
- **Fix (same day):** on a Windows PC the first start stopped silently after removing the old containers. The data volumes are now created by Docker Compose itself (a hand-made one could make Compose refuse it or ask a hidden question), the copy has "started" and "finished" markers so an interrupted copy is redone, a volume left by the first version is saved aside if it differs and then replaced, every Docker step shows its output with a "still working" line and has a time limit, and every Docker command is written to `.run/launcher.log`.
- Tested here: the rename of a real old "infra" project and an old "prod" project with data (backup, copy, accounts and rows kept), each port case with another program holding the port, and a local PostgreSQL with a different password on 5432. Not run: Windows (Docker Desktop's port handling may differ), the backend and browser suites (only the launcher, compose files and DbSetup changed; DbSetup also got connection timeouts).

## Update 9: start and stop scripts for every environment (built and tested locally)
- **One command per environment, everything built for you:** dev (`START.cmd` / `./scripts/start.sh`), phone app (`START-MOBILE.cmd` / `./scripts/mobile.sh`), local staging in Docker (`START-STAGING.cmd` / `./scripts/start.sh staging`, http://localhost:8090) and production (`./scripts/start.sh production`), each with a matching stop. All are thin wrappers around `scripts/run.mjs`, which also has status, logs, backup, restore, reset-db and create-admin for every environment.
- **Nothing to prepare by hand:** dev starts Docker Desktop if it is installed but not running, then the database container. Staging and production write their settings file with random secrets on the first start, build the image, wait for the health check and create the first accounts (one-time passwords printed and saved privately). Production asks one question, once (the site address), and backs up before every later start. Backup and restore work inside Docker, so no PostgreSQL tools are needed on the computer.
- **Bugs found by the cross-check and fixed:** `prod.env.example` had notes after empty settings, which Docker reads as the value (`MEDIA_ORIGINS=   # note`), so production could not start from the template; the documented first-account command (`docker compose run`) could never work in production (fixed address already taken); there was no `.dockerignore`, so a Windows `node_modules` would have been copied into the Linux image; `prod.env` was not in `.gitignore`; Expo rewrote `frontend/mobile/tsconfig.json` on its first start; staging's first port choice (8081) clashes with Expo; one deprecated Jackson call (the build now has no warnings). The old Maven paths and `_env.sh`/`_env.ps1` helpers were removed.
- **Not changed, because an automatic safety check blocked the edit:** `docs/DEPLOYMENT.md` still shows the old manual steps, including the `docker compose run` first-account command that does not work. `START_HERE.md`, `docs/RUNBOOK.md` and the comment in `infra/prod/docker-compose.prod.yml` have the correct steps.
- Tests: backend 255/255, browser 48/48, mobile typecheck and Android/iOS bundles, all generators up to date, smoke and both stress scripts PASS. Launcher runs listed in TEST_REPORT.

## Update 8, part C: generated typed API client (ARC-04 finished; built and tested locally)
- **One client, generated from the contract:** `node scripts/gen-api-client.mjs` writes `api.gen.ts` into the web and mobile apps from `packages/contracts/openapi.json`: a named function for each of the 347 routes (for example `client.getNotices({ exam })`), required and URL-encoded path parameters, and a query object.
- **The compiler now checks every call:** the apps' `get/post/put/del` (web) and `api(method, path)` (mobile) accept only a method and path that exist in the contract. A typo, a removed route or the wrong method no longer compiles. Every existing call already matched; 9 calls that built query strings by hand now use the named functions, which also encode the values.
- **Kept current by a test:** `ApiClientTest` fails if the client is older than `openapi.json` or the two copies differ (checked by changing the spec on purpose). The spec generator also had one invalid operation name (`getPlanCalendar.Ics`), now `getPlanCalendarIcs`.
- **Not typed:** request and response bodies (the contract has no schemas for them; KI-111).
- Tests: backend 255/255, browser 48/48, web and mobile typecheck, web build, Android and iOS bundles, mobile equation parser 3/3.

## Update 8, part B: Spring Boot rewrite (ARC-04; built and tested locally)
- **All 347 routes are Spring MVC controller methods** on Spring Boot 4.2.1 / Spring Framework 7.1.1 with embedded Tomcat 11.0.30 (virtual threads). Each of the 32 modules is a `@Controller`; health, readiness, system and metrics moved to `SystemController`. The JDK `HttpServer` is gone from the product (test fakes of outside services still use it).
- **Same API, same rules:** error bodies, status codes, the JSON content-type check, per-route body limits (413), security headers and CSP, ETag/304, gzip, request ids, logging and metrics all behave as before. The existing 252 backend tests and 48 browser tests pass unchanged; new `SpringWebIT` checks the mapped routes equal the OpenAPI file exactly. `scripts/check-contract.py` and `gen-openapi.py` now read the Spring annotations.
- **Set up by hand, no auto-configuration** (ADR-010). Not adopted: Spring Security, Spring Data, Maven/Gradle (jars stay in `backend/libs`, SHA-1 checked against Maven Central). Typed API clients are still not generated, so ARC-04 was PARTIAL until part C below.
- **Also fixed:** the production Docker health check used `sh`, which has no `/dev/tcp` in that image, so it could never pass; it now uses `bash` (checked on this machine's bash, not in the image). Tomcat's own error page no longer shows its version.
- Version 0.12.0. Tests: backend 254/254, browser 48/48, contract 347/347, 21 start-up checks as expected.

## Update 8, part A: the last non-Spring gaps (built and tested locally)
- **All web pages translatable (CNT-09):** the text of every remaining page (Study, Account, Dashboard and family pages, Notebook, profile and diagnostic, and every teacher, institute, content-team and platform page) now comes from interface strings: about 1,760 new strings, moved by `scripts/i18n-extract.mjs` (TypeScript compiler, not text search). An approved Hindi or Telugu string replaces the English at once; anything not yet translated stays English. Still English: messages written by the server (notes, errors), some lists defined in code (for example the names of event types), and every string until a translator writes and a second person approves it.
- **Tests and calendar on the phone:** the mobile app now has the timed test runner (instructions and declaration, paper language and English alongside, NTA palette states kept on the server, Save and next / Mark for review and next / Clear response, passages, paired-paper notice, autosave, server clock, submit confirmation, results with released solutions) and a Calendar screen (suggested times around busy hours, weekly timetable add and delete). Typechecked and bundled only; never run on a phone.
- **Doubt photos read for teachers (DBT-01):** "Read text from photo" sends the photo to the configured OCR service and keeps the machine-read text with the photo, labelled as such; a text-only AI model then gets that text in its draft. Needs `OCR_PROVIDER=http` (tested against a fake only).
- **AI language help for students (AI-02):** "Explain (AI, not reviewed)" on practice questions and lesson sections, in simpler English, Hindi or Telugu. You asked for it after my note: it is its own switch (off by default), never during a test, never gives the answer before the student has answered, cites the text it explains, and always says it was not checked by a teacher; students can report a reply.

## Update 7, batch 1 (built and tested locally)
1. **Group assignments (TCH-01):** a test can be assigned to one group of a class; only its members see it, can start it or appear in its gradebook. A group with assigned work cannot be deleted (that would widen the audience).
2. **Remedial work (TCH-01):** from a class assignment, students below a chosen % get fresh questions (never from the original test, easiest first) on the concepts where they lost most marks, as a new group with its own assignment. Preview first; audited.
3. **PDF import (CNT-07):** Apache PDFBox reads the text layer; questions are cut into drafts (stems, options on their own lines or on the stem line, answers, solutions, a list of what is missing) and checked by the normal import preview. Scanned pages are read only when an OCR service is configured (`OCR_PROVIDER=http`); otherwise they are reported.
4. **Page text in Hindi/Telugu (CNT-09):** the Tests (whole exam screen), Practice and Lessons pages now use approved interface strings; Plan, Study and staff pages follow in batch 2 or stay English (see below).
5. **Bilingual view (CNT-09):** English beside the Hindi/Telugu text for lessons, practice questions, test questions and passages, when a reviewed translation exists.
6. **Equations on mobile (CNT-05):** drawn natively (fractions, powers, roots, scripts, Greek letters) from the LaTeX, with the plain reading for screen readers and as the fallback. Not seen on a device.
7. **Malware scanning (DBT-01):** every upload (media files, doubt photos, PDFs) goes to a ClamAV daemon when `AV_PROVIDER=clamd`; infected files are refused, and nothing is stored if the scanner cannot answer. Tested against a fake daemon only.
8. **Linked passages (ASM-07):** immutable passages shared by several questions, with Hindi/Telugu translations approved by a second person; the test builder takes a passage's questions together and tests keep them next to each other.
9. **JEE Advanced paired papers (ASM-07):** two tests form one exam; Paper 2 opens after Paper 1 is submitted; combined raw marks per subject for the student and the class.
10. **CBT fidelity (ASM-07):** instructions with a declaration, paper language chosen at the start and switchable during the test (marks never depend on it), NTA palette states including "not visited" (kept on the server), Save and next / Mark for review and next / Clear response, and an on-screen number keypad.

**Tests (batch 1, fresh databases):** backend 239/239, browser 45/45, mobile equation parser 3/3, web and mobile typecheck, Android/iOS bundles, API contract 333/333, 6 new start-up checks. Not run: real ClamAV or OCR, a phone, screen readers.

**Bugs found on the way:** every DELETE from the web app (removing a bookmark, highlight, note, formula, group, office-hour booking or error cause) was refused by the server because it carried no JSON content type (fixed in `api.ts`; the paired-papers browser test covers it). A guardian-consent test depended on test order (it consented to a hard-coded notice version; fixed to use the version in force).


## Update 7, batch 2 (built and tested locally)
11. **Calendar time blocks (LRN-03):** each day's items are suggested at times inside the student's study hours, around busy blocks, with a 5-minute break after each; a student can pin an item to a time (refused if it clashes) and export the week as an .ics file for their own calendar app.
12. **School/coaching timetable (LRN-01):** weekly school, coaching and travel hours and one-off busy times; the day's plan shrinks to the free time and says so.
13. **Plans beyond today (LRN-01/03):** the week view shows a forecast for the next six days from today's evidence. It is never saved, is re-made each morning and does not repeat the same lesson or repair.
14. **Offline storage screen (OFF-01):** what is on the phone, sizes, expiry, remove one item or everything (saved answers are never deleted), and answers the server did not accept.
15. **Background sync (OFF-01):** saved answers are sent when the phone's operating system allows a background task (at most every 30 minutes) and whenever the app comes back to the front. Can be switched off. Never run on a phone.
16. **Email verification (ID-06):** single-use 24-hour links; a password reset also confirms the address; reminders and summaries are emailed only to confirmed addresses.
17. **AI help with doubt photos (AI-02, optional):** a teacher's doubt draft includes the student's photo only when the AI model is configured as able to read images (`AI_VISION=true`); otherwise the draft says the photo was not read.
18. **AI language help (AI-02, optional):** machine translation drafts (Hindi/Telugu) of lessons, questions and passages for translators, using the approved glossary. Structure and option ids are kept or the draft is refused. A person saves it as machine-assisted, and a second person must approve it. Learners are never shown machine text.
19. **AI authoring drafts (AI-02, optional):** a draft question from a concept's published lessons, checked by the normal rules; saved only by the author, marked `AI_DRAFT`, then reviewed as usual. Authoring AI is its own switch, off by default.
20. **Shared design tokens (ARC-03):** one token file generates the web CSS and the mobile theme; a test fails if they drift.

**Not done from the old list, honestly:** learner-facing AI "language help" (explaining questions in Hindi/Telugu) was deliberately not built, because unreviewed machine text would reach students. Page translation covers the learner pages Tests, Practice, Lessons and Plan; Study, Account, Dashboard, Notebook and all staff pages are still English. Tests are still web-only.

## Update 6 summary (completion work)

**Nearly complete from a coding perspective.** Every feature in `docs/FEATURE_MATRIX.md` has been started (50 done at demo grade, 35 partial, 3 blocked, none unstarted). Most partial and blocked items wait for things code cannot supply (reviewed content, sign-off, the owner's accounts, devices, reviews). **A smaller set of real code gaps remains** (listed below under "Coding still open"). **NEETIITPro is not ready to launch:** the Launch page reports every exam as not ready, all lessons and questions are still unreviewed demo content, and no real provider has ever been used.

## What this update adds
- **Phase 9 (recreated after the environment was reset):** launch scope (NEET-UG, JEE Main, JEE Advanced 2027 in English, Hindi and Telugu), quality gates, per-subject sourcing decisions, attestations, readiness per exam; blind answer-key checks, question translations, audits, clarity signals and the pilot gap report; syllabus import, verification by a second person and sign-off. `docs/LAUNCH.md`.
- **Learners:** study tools (bookmarks and collections, highlights, private notes, formula notebook, search, SM-2 flashcards, a daily set, alternate methods, previous-year labels for licensed questions only, study timer, milestones, an opt-in effort board), a deeper scorecard (estimated time per question, how sure vs how right, own reasons for lost marks), confidence in tests, lesson media (images with alt text, captioned videos with transcripts, audio, a projectile simulation, downloadable notes), sharing settings for parents, phone and channel choices.
- **Teachers:** groups, rubrics, practice heatmap, office hours, weekly topic plan, extra time, printable paper, paper (OMR) answers confirmed by the student, key policies (drop or accept another answer), cohort statistics only from 10 attempts, students' scorecards.
- **Parents:** weekly summary (screen and notification), limited by what the student shares.
- **Institutes and platform:** announcements, feature switches, support requests, moderated community, audit viewer, provider health, usage, campuses, logo, read-only integration API with scoped keys.
- **Content team:** media files (type-checked, alt text, rights), Markdown import preview, unit and formula checks, official source monitoring, interface translations (Hindi/Telugu, second-person approval, English fallback).
- **Real providers, switched off:** SMTP email, Expo push (the app registers its token), a JSON SMS gateway, Razorpay Payment Links, Jitsi rooms. **Each was tested only against a fake local server** (Jitsi not at all) and needs the owner's account, credentials and approval.
- **Background jobs:** notification delivery every 5 minutes with retries and no double sending, hourly reminders, Monday weekly summaries, optional source monitor.

## Bugs found and fixed on the way (each now has a test)
- Uploads over about 730 KB were silently cut at 1 MB and failed, including doubt photos well below their 2 MB limit; bodies over the limit are now refused with 413, media get 21.5 MB, doubt photos 3 MB, and the proxy allows 22 MB.
- The page security policy would have blocked every lesson video; video hosts are now one list (`MEDIA_ORIGINS`) used by both the policy and lesson checks.
- Erasure and the data export missed every table added after Phase 8 (notes, highlights, posts, support requests, phone).
- A parent page crashed when the student had stopped sharing progress.
- An institute admin could set a key policy on a shared platform test, changing other institutes' marks; and when a policy left a student's marks unchanged, the student never saw the dropped-question note.
- An author could not translate their own question (the form took its options from the blind key-check, which rightly refuses the author).
- Interface strings were read from the wrong folder (would never have loaded); `-x^2` was evaluated as `(-x)^2`; an ambiguous SQL column broke alternate methods; notifications were sent inside a database transaction; two controls shared the name "Language".

## Tests (this update, final build, fresh databases)
- Backend: **229 passed, 0 failed** (`java backend/Build.java test`).
- Browser: **42 passed, 0 failed**, twice in a row (re-runnable).
- Web typecheck and build, mobile typecheck and Android/iOS bundles, API contract (320 routes), and 15 production-mode start-up checks: all passed (`docs/TEST_REPORT.md`).

## Coding still open (after update 8)
- None from the feature list. Optional: schemas for request and response bodies in the contract (KI-111). The rest needs people, accounts or devices (below).

## What only people, accounts or devices can do now
1. **Content:** write or license, review and translate the lessons, questions and mock tests for every objective; enter and verify the official 2027 syllabi and exam profiles (`docs/LAUNCH.md`).
2. **Decisions:** agree the launch gates; choose the source per exam and subject; confirm prices and GST with a CA; legal review of privacy, minors' consent and the notices.
3. **Accounts (owner's approval):** SMTP mail, Expo/FCM/APNs, an SMS gateway with DLT registration, Razorpay, a Jitsi server, a video host; then a supervised first use of each.
4. **Devices and platforms:** build and run the mobile app on Android and iOS (EAS project id, signing), screen-reader checks; run the Windows scripts; build and run the Docker production files on a staging server.
5. **Reviews:** external security test; manual accessibility pass; a pilot with real learners.
6. **Engineering (optional):** body schemas in the API contract (KI-111).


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
