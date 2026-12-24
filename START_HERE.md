# NEETIITPro - start here

A working local copy of the NEETIITPro learning platform for NEET-UG, JEE Main and JEE Advanced preparation (coding complete; content, reviews and real providers still to come). It runs on your own computer; nothing is deployed anywhere.

**What you get:** sign-in with roles, lessons with figures and equations, practice with hints, timed tests with scoring and a repair plan, a study plan with spaced revision and an error notebook, a content studio, teaching tools (classes, assignments, attendance, doubts, meetings) and institute administration. **What you do not get:** a complete NEET/JEE syllabus. The 4 lessons and 40 questions are demo content that no subject expert has reviewed.

## 1. Install three things (once)
| Tool | Version | Check it in a terminal |
|---|---|---|
| Java **JDK** (the full JDK, not just a JRE) | 21 or newer | `java -version` and `javac -version` |
| Node.js | 20 or newer (LTS) | `node -v` |
| A database: **Docker Desktop** (easiest) **or** PostgreSQL 16 | any recent Docker Desktop, or PostgreSQL 16 | **With Docker you do not create any database or user and you need no password:** the launcher starts PostgreSQL in a container and everything is set up for you. If you prefer your own PostgreSQL, its service must be running |

If you use your own PostgreSQL instead of Docker, the launcher may ask once for the password of its `postgres` user (the one chosen when PostgreSQL was installed) to create the NEETIITPro database. You never need to create a database user yourself.

## 2. Start everything with one command
The launcher checks your tools, **starts Docker Desktop if it is installed but not running**, starts or creates the database, **compiles the backend**, **installs and builds the web app**, starts the server, waits until it is ready and opens your browser. You do nothing else.

| What | Windows (double-click, or run in the project folder) | macOS / Linux |
|---|---|---|
| **Start on this computer** (dev) | **START.cmd** | `./scripts/start.sh` |
| Stop it | **STOP.cmd** (`STOP.cmd --all` also stops the dev database container) | `./scripts/stop.sh` (`--all`) |
| **Phone app** (Expo Go on a phone on the same Wi-Fi) | **START-MOBILE.cmd** | `./scripts/mobile.sh` |
| **Staging** on this computer (production image and settings, in Docker) | **START-STAGING.cmd** / **STOP-STAGING.cmd** | `./scripts/start.sh staging` / `./scripts/stop.sh staging` |
| **Production** (a Linux server with Docker; the owner's decision) | - | `./scripts/start.sh production` / `./scripts/stop.sh production` |
| Is it running? | `scripts\health.ps1 [staging\|production]` | `./scripts/health.sh [staging\|production]` |
| Backup / restore into a scratch database | `scripts\backup.ps1 [env]` / `scripts\restore.ps1 <file> [env]` | `./scripts/backup.sh [env]` / `./scripts/restore.sh <file> [env]` |

All of these call one launcher, `node scripts/run.mjs <command> [dev|staging|production]` (list of commands at the top of that file), so they behave the same everywhere.

The first run takes a few minutes (it downloads the web libraries and, with Docker, PostgreSQL). Later runs take about half a minute. Running start again always replaces the running copy with a fresh build. If a port is taken, the launcher uses the next free one and prints the address. In Docker Desktop the stacks appear as **neetiitpro-dev**, **neetiitpro-staging** and **neetiitpro-prod**.

Open **http://localhost:8080** if the browser does not open by itself. Development accounts (password `NEETIITPro#Dev2026`): `student@demo.neetiitpro.local`, `parent@demo.neetiitpro.local`, `teacher@demo.neetiitpro.local`, `admin@demo.neetiitpro.local`, `author@neetiitpro.local`, `reviewer@neetiitpro.local`, `approver@neetiitpro.local`.

**Staging and production** need Docker (and Node.js to run the launcher); Java is not needed there, because the image is built inside Docker. On the first start the launcher writes the settings file (`infra/staging/staging.env` or `infra/prod/prod.env`) with new random secrets, and creates the first accounts. Their one-time passwords are printed and saved in `.run/<env>-first-accounts.txt` (delete it after the first sign-in). Staging runs at **http://localhost:8090** with no demo accounts and sandbox payments. Production asks one question, once: the site address (or pass `--site=app.your-domain.in`). Every later production start takes a backup first. Details: `docs/DEPLOYMENT.md`.

### If something goes wrong
| Message | What to do |
|---|---|
| "Java was not found" / "version 21 or newer is required" / "no compiler (javac)" | Install JDK 21 (for example Eclipse Temurin from https://adoptium.net) and open a new terminal |
| "PostgreSQL is not running or not reachable" | Start the PostgreSQL service (Windows: Services -> postgresql-x64-16 -> Start), then run again |
| It asks for a PostgreSQL administrator password | This only happens with your own PostgreSQL, when it cannot get in by itself. Type the password of the `postgres` user (typed characters show as `*`; empty is refused). If you did not install PostgreSQL yourself, press Ctrl+C and use Docker Desktop instead: then no password is ever needed |
| It mentions a database or user from an older version | You have an old `.env` file in the project folder. The launcher now ignores such old values and says so; you can simply delete the `.env` file |
| "Port 8080 is used by another program; using port 8082 instead" | Nothing to do: the launcher picked a free port and prints the address to open. It does the same for the dev database (5432), staging (8090) and Expo (8081), and remembers the choice in `.run/`. Only production cannot move: it needs ports 80 and 443 |
| "The server did not become ready" | The launcher prints the last lines of `.run/backend.log`; send them to whoever is helping you |
Create the database by hand instead (only if you prefer): in a PostgreSQL SQL window run `CREATE ROLE neetiitpro LOGIN PASSWORD 'neetiitpro_dev_only' CREATEDB; CREATE DATABASE neetiitpro OWNER neetiitpro; CREATE DATABASE neetiitpro_test OWNER neetiitpro;`.
Settings (port, database, passwords) can be changed in a `.env` file; see `.env.example`.

## 3. Run the automated tests (optional)
```
java backend/Build.java test                      # 255 backend tests (uses the neetiitpro_test database the launcher created)
cd tests/e2e && npm ci && npx playwright install chromium && npx playwright test   # 48 browser tests (the app must be running, with AI_ENABLED=true AI_PROVIDER=extractive)
```
On a machine where Playwright's own browser can be downloaded, set `E2E_USE_PLAYWRIGHT_BROWSER=1` for the browser tests.

## 4. Try the main flows
1. Student: Lessons -> Projectile Motion -> recall check -> Practise this topic -> Tests -> Start test -> submit -> read the result and repair plan.
2. Student: open a lesson, choose "Report a problem", then sign in as `author@neetiitpro.local` -> Content studio -> Learner reports.
3. Teacher (`teacher@demo.neetiitpro.local`) -> Teaching -> Build a test -> Preview paper -> Create test; then Assignments -> pick the test, open it now and close it in a few hours. Sign in as a student, take it, and notice that solutions are held back until the window closes. Back as the teacher, open the Gradebook.
4. Student -> Today's plan: fill in your study profile, take the baseline check, then see the plan; skip an item (a reason is required). Answer a practice question wrongly and look at the Error notebook.
5. Admin (`admin@demo.neetiitpro.local`) -> Institute: add a student and note the temporary password; sign in as that student and you must choose a new password. Teacher -> Classes: create a class, add the student by email, schedule a session, mark attendance. Student -> Doubts: ask a doubt with a photo; teacher -> Doubts: tick Physics and answer it.
6. Author -> Content studio -> Items: create a draft lesson, edit it with the block editor; submit; sign in as reviewer then approver to approve and publish. Nobody can approve their own work.
7. **Phase 8:** any account -> **Account and privacy**: set up two-step sign-in with an authenticator app, look at sign-in activity, record consents, download your data, ask for deletion. Student -> **Plans** -> Buy -> the **sandbox** page ("no money moves") -> receipt -> ask for a refund; admin -> **Billing and privacy**: approve the refund, create coupons, grant a scholarship, approve deletion requests. Forgotten password: "Forgot your password?" on the sign-in page; in development the link appears at `/api/v1/dev/outbox?to=<email>` because no email is sent. **Prices are placeholders. Real payment, email, SMS and push adapters exist but are switched off; they need the owner's accounts and approval.**
8. **Admission notices:** `author@neetiitpro.local` -> Manage notices -> create a draft with its source; `approver@neetiitpro.local` ticks "I opened the source..." and publishes; any student -> Admission notices. **Tax and prices:** `platform.admin@neetiitpro.local` -> Platform: enter GST details (only what your CA advises), confirm real prices, publish reviewed legal notices. Institute admin -> Billing and privacy -> Students' dates of birth.
9. **Study tools:** `student@demo.neetiitpro.local` -> **Study tools**: today's set, flashcards (mark a lesson as read first), bookmarks, notes, formulas, search, study timer, milestones. On a lesson: ☆ Bookmark, Copy formulas, Highlight selected text, Download study notes. After a test: the **Scorecard** (time per question, how sure you were, why marks were lost).
10. **Teaching extras:** `teacher@demo.neetiitpro.local` -> **Teaching** -> **Class tools** (topic heatmap, groups, rubrics, office hours, topic plan) and **Exam room** (scorecards, extra time, print the paper, enter paper answers, statistics, fix a key). **Community** -> Moderation.
11. **Operations:** `admin@demo.neetiitpro.local` -> **Operations** (announcements, feature switches, campuses and logo, API keys, weekly summaries, usage, audit trail) and **Help and support** -> Requests to answer. Reviewers and approvers: **Content tools** (media files, Markdown import, unit and formula checks, alternate methods, previous-year marking, interface translations, official source checks).


## Optional AI (off by default)
Everything works without AI. To try the AI helpers without any external service, put `AI_ENABLED=true` and `AI_PROVIDER=extractive` in a `.env` file, restart, then sign in as the admin, open **Institute -> AI helpers** and turn them on. This uses a rule-based adapter that is **not** an AI model. Connecting a real AI service is described in `docs/AI.md`; none has been tested.

## 5. Where things are
`AGENTS.md` (read first, for you or any AI tool) · `docs/STATUS.md` and `docs/HANDOFF.md` (what is done, what is next) · `docs/RUNBOOK.md` (operations) · `docs/MASTER_SPEC.md` (the full requirements) · `docs/FEATURE_MATRIX.md` (every feature, its phase and status) · `docs/KNOWN_ISSUES.md` (honest limitations).

## 6. Keep building on it
It is a normal git repository (`git log` shows the history). Give `AGENTS.md` to Claude, Cursor or Codex, tell it to read the docs it lists, and say what you want next. Use one branch per tool at a time.

## Safety notes
Development passwords and demo accounts are for your own computer only. Never put the dev server on the internet: use `start production`, which runs behind Caddy with HTTPS, requires two-step sign-in for staff and seeds no demo accounts (see `docs/DEPLOYMENT.md` and `docs/KNOWN_ISSUES.md`). Starting production is the owner's decision.

## Mobile app (Expo) - read this before you rely on it
The phone app is in `frontend/mobile`. **START-MOBILE.cmd** (or `./scripts/mobile.sh`) starts the server if needed, installs the app's libraries, finds this computer's address on your Wi-Fi and starts Expo: install **Expo Go** on the phone and scan the QR code. On Windows, allow Java on private networks when asked, or the phone cannot reach the server. It has been typechecked and bundled for Android and iOS, but **I could not build an APK or run it on any device or emulator**, so treat it as untested on real hardware. Details: `docs/MOBILE_PARITY.md`. Offline rules: `docs/OFFLINE.md`.
