# Runbook (beginner-friendly)

Everything below was executed on Linux (Ubuntu 24, JDK 21, Node 22, PostgreSQL 16, Docker 29) unless marked **not executed**. The PowerShell scripts were run with PowerShell 7 on Linux; the `.cmd` files and Windows itself were **not executed**.

## 1. Prerequisites
| Tool | Version | Check |
|---|---|---|
| JDK | 21 | `java -version` |
| Node.js | 22 LTS | `node -v` |
| PostgreSQL | 16 | `pg_isready -h localhost` |
| Python 3 | 3.10+ | only for seed/matrix scripts |

**Windows:** install the same tools (JDK 21, Node, PostgreSQL, Git). The backend builds with `java backend\Build.java` (cross-platform; no Maven). `scripts\*.ps1` equivalents exist but were never executed. A prebuilt web app ships in downloads at `frontend/web/dist`, so Node is optional just to run.

## 2. Database
You normally do nothing: `node scripts/run.mjs start` checks the database. If PostgreSQL is not running and Docker is installed, it starts PostgreSQL in a container (`infra/docker-compose.yml`), which already contains the `neetiitpro` role and databases. If the role or databases are missing it creates them, first trying logins it already knows (`PG_ADMIN_USER`/`PG_ADMIN_PASSWORD`, the Docker container's own account, the application role) and only then asking for the `postgres` password. A `.env` that still names the previous project is ignored with a note. By hand: `CREATE ROLE neetiitpro LOGIN PASSWORD 'neetiitpro_dev_only' CREATEDB; CREATE DATABASE neetiitpro OWNER neetiitpro; CREATE DATABASE neetiitpro_test OWNER neetiitpro;`. Change the password for anything beyond your own computer.

## 3. Build and start (one command per environment)
| What | Windows (double-click, or run in the project folder) | macOS / Linux |
|---|---|---|
| **Start on this computer** (dev) | **START.cmd** | `./scripts/start.sh` |
| Stop it | **STOP.cmd** (stops the server and the dev database container; `--keep-db` leaves the database running) | `./scripts/stop.sh` (`--keep-db`) |
| **Phone app** (Expo Go on a phone on the same Wi-Fi) | **START-MOBILE.cmd** | `./scripts/mobile.sh` |
| **Staging** on this computer (production image and settings, in Docker) | **START-STAGING.cmd** / **STOP-STAGING.cmd** | `./scripts/start.sh staging` / `./scripts/stop.sh staging` |
| **Production** (a Linux server with Docker; the owner's decision) | - | `./scripts/start.sh production` / `./scripts/stop.sh production` |
| Is it running? | `scripts\health.ps1 [staging\|production]` | `./scripts/health.sh [staging\|production]` |
| Backup / restore into a scratch database | `scripts\backup.ps1 [env]` / `scripts\restore.ps1 <file> [env]` | `./scripts/backup.sh [env]` / `./scripts/restore.sh <file> [env]` |

All of these call one launcher, `node scripts/run.mjs <command> [dev|staging|production]` (list of commands at the top of that file), so they behave the same everywhere.

**dev** runs, in order: tool check (JDK 21, Node 20) -> database (starts Docker Desktop and the `neetiitpro-db` container if needed) -> `java backend/Build.java` -> `npm ci` (only when the lock file changed) and `npm run build` in `frontend/web` -> starts the server from a private copy in `.run/runtime` -> waits for `/api/v1/ready` -> opens the browser. `--no-browser` and `--skip-web` are available; `node scripts/run.mjs build` compiles without starting.

Docker project names are fixed: **neetiitpro-dev** (dev database), **neetiitpro-staging**, **neetiitpro-prod**. Before update 10 dev and production took their folder names ("infra", "prod"); the first start after the update backs up the old database, removes the old containers and copies each old volume into the new one. The old volumes are kept until you delete them (`docker volume rm infra_neetiitpro-pgdata`, `prod_pgdata`, `prod_caddy-data`, `prod_caddy-config`).

**staging** and **production** run `docker compose up -d --build` on `infra/staging/docker-compose.staging.yml` or `infra/prod/docker-compose.prod.yml`, after creating the settings file with random secrets (a value already set is never changed; Docker gets only that file's settings, never your shell's). They wait until the app container is healthy and create the first accounts on an empty database. Production asks once for the site address, and backs up the database before every later start. `node scripts/run.mjs logs <env>` shows the server log; `create-admin production institute ...` adds an institute.

## 4. Sign in (development only)
Open http://localhost:8080. Password for every demo account: `NEETIITPro#Dev2026`.
`student@demo.neetiitpro.local`, `student2@demo.neetiitpro.local` (used by tests), `parent@demo.neetiitpro.local`, `teacher@demo.neetiitpro.local`, `admin@demo.neetiitpro.local`, `author@neetiitpro.local`, `reviewer@neetiitpro.local`, `approver@neetiitpro.local`, `student@north.neetiitpro.local` and `parent@north.neetiitpro.local` (second institute, for isolation tests), `platform.admin@neetiitpro.local`. These are created only when `APP_ENV=dev`.

## 5. Stop
`STOP.cmd` / `./scripts/stop.sh [staging|production]`. Dev stops the server (from `.run/backend.pid`, or the process on the dev port if that file is missing) and the database container `neetiitpro-db` (`--keep-db` leaves it running); staging and production stop their containers and keep the data. Dev log: `.run/backend.log` (JSON lines, secrets redacted).

## 6. Reset data (destructive)
`./scripts/reset-dev-db.sh` (or `.ps1`) empties the dev database after you type its name; the next start re-migrates and re-seeds. It refuses unless `APP_ENV=dev` and the database is `neetiitpro` or `neetiitpro_test`. `reset-dev-db.sh staging` deletes the staging database volume (type `staging`). Production is always refused.

## 7. Backup and verified restore
```bash
./scripts/backup.sh [staging|production]                 # backups/neetiitpro-<env>-<UTC time>.dump (inside Docker when the database is there; no PostgreSQL tools needed)
./scripts/restore.sh backups/<file>.dump [env]           # into a SCRATCH database (default neetiitpro_restore_check, or --target=name) and prints row counts
```
Compare the counts with the live database, then drop the scratch database. Restoring over the live database is refused.

## 8. Run the tests
```bash
java backend/Build.java test                     # 255 backend tests (uses database neetiitpro_test and wipes it)
# app must be running for browser tests:
cd tests/e2e && npm ci && npx playwright test    # 48 browser tests (start the app with AI_ENABLED=true AI_PROVIDER=extractive)
```
Browser binaries: in the build sandbox downloads were blocked, so the config uses the Chromium inside the npm package `@sparticuz/chromium`. On your machine run `npx playwright install chromium` and set `E2E_USE_PLAYWRIGHT_BROWSER=1`. The e2e global setup deletes the learning state of `student2@demo` in the dev DB so the suite can be re-run.

## 9. Environment variables (see `.env.example`)
`APP_ENV`, `PORT`, `DB_URL`, `DB_USER`, `DB_PASSWORD`, `SESSION_TTL_HOURS`, `SEED_DEMO_USERS`, `AI_ENABLED` (must stay false in Phase 1), `SEED_DIR`, `WEB_DIST`, `EXPO_PUBLIC_API_URL` (mobile). Outside `dev` the app requires `DB_PASSWORD` to be set explicitly and does not seed demo users unless `SEED_DEMO_USERS=true` (never set that on a shared or production server: demo accounts share a published password). Never commit `.env`.

Phase 8 adds: `MFA_ENCRYPTION_KEY` (required outside dev), `MFA_REQUIRED_FOR_PRIVILEGED` (default on outside dev), `PUBLIC_URL` (reset links), `PAYMENT_PROVIDER` (`none` default outside dev, or `sandbox`), `PAYMENT_WEBHOOK_SECRET`, `METRICS_TOKEN`, `TRUSTED_PROXIES`, `GUARDIAN_CONSENT_FOR_MINORS` (default on outside dev). Tax set-up, real prices and legal notices are entered on the Platform page (platform admin), not in settings. Production settings and first accounts: `docs/DEPLOYMENT.md`.

## 9a. Development helpers (Phase 8)
- Emails are not sent: `GET /api/v1/dev/outbox?to=<email>` shows what would have been sent (password-reset links, security alerts). Exists only with `APP_ENV=dev`.
- Sandbox payments: Plans -> Buy -> the sandbox page offers "successful" and "failed" payment; each sends a correctly signed webhook. No money moves.
- `python3 scripts/stress-billing.py` (dev database only) checks the money paths under concurrency.

## 10. Mobile (Expo)
`START-MOBILE.cmd` / `./scripts/mobile.sh`: starts dev if it is not running, `npm ci` in `frontend/mobile` (only when its lock file changed), sets `EXPO_PUBLIC_API_URL` to this computer's Wi-Fi address (or the value in `.env`) and runs `npx expo start`; scan the QR code with Expo Go. Android emulator: press `a` (or set `EXPO_PUBLIC_API_URL=http://10.0.2.2:8080`). A JavaScript bundle check was executed; an APK build and device run were **not**. iOS needs macOS, Xcode and Apple signing: **not verified**.

## 11. Troubleshooting
| Symptom | Likely cause / safe fix |
|---|---|
| `connection refused` on 5432 | PostgreSQL not running. Unix: `sudo pg_ctlcluster 16 main start` (or `sudo systemctl start postgresql`). |
| "Backend exited during startup" | `tail .run/backend.log`. A message about an exam profile means a VERIFIED profile's rules changed in the seed: create a new profile version instead. |
| Port 8080 busy | Handled: the launcher uses the next free port (never 8081 or 8090) and prints the address; `.run/dev-port` remembers it for status, stop and the phone app. Same for the dev database (5432 -> 5433 and up, in `.run/dev-db-port`), staging (written into `staging.env`) and Expo. Production stops with a message, because it needs 80 and 443. |
| Blank page at `/` | web not built: `cd frontend/web && npm run build`. |
| Tests fail with `refusing to reset a non-test database` | intended safety guard; point `DB_URL` at a database whose name contains `test`. |
| Login says too many failed attempts | wait 15 minutes. The limit is stored in the database (8 failures per email+address, 40 per address), so restarting does not reset it. |
