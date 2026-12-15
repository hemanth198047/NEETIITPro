# Runbook (beginner-friendly)

Everything below was executed on Linux (Ubuntu 24, JDK 21, Node 22, PostgreSQL 16) unless marked **not executed**. Windows PowerShell scripts exist but were **not executed** (no PowerShell in the build environment).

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

## 3. Build and start (one command)
```bash
node scripts/run.mjs start       # = ./scripts/start.sh | .\scripts\start.ps1 | START.cmd
```
It runs, in order: tool check (JDK 21, Node 20) -> database -> `java backend/Build.java` (compiles the backend, verifies `app/neetiitpro/App.class`) -> `npm ci` (only when the lock file changed) and `npm run build` in `frontend/web` -> starts the server from a private copy in `.run/runtime` -> waits for `/api/v1/ready` -> opens the browser. `--no-browser` and `--skip-web` are available. `node scripts/run.mjs build` compiles and builds without starting. `node scripts/run.mjs status` shows health. The Windows batch and PowerShell files only call this script. The launcher was tested end to end on Linux; **the Windows wrappers and Windows path handling were not executed in the build environment**.

## 4. Sign in (development only)
Open http://localhost:8080. Password for every demo account: `NEETIITPro#Dev2026`.
`student@demo.neetiitpro.local`, `student2@demo.neetiitpro.local` (used by tests), `parent@demo.neetiitpro.local`, `teacher@demo.neetiitpro.local`, `admin@demo.neetiitpro.local`, `author@neetiitpro.local`, `reviewer@neetiitpro.local`, `approver@neetiitpro.local`, `student@north.neetiitpro.local` and `parent@north.neetiitpro.local` (second institute, for isolation tests), `platform.admin@neetiitpro.local`. These are created only when `APP_ENV=dev`.

## 5. Stop
`node scripts/run.mjs stop` (STOP.cmd on Windows, `scripts/stop.sh` elsewhere; it stops only the PID in `.run/backend.pid`). Logs: `.run/backend.log` (JSON lines, secrets redacted).

## 6. Reset dev data (destructive, dev DB only)
`bash scripts/reset-dev-db.sh` - asks you to type the database name. Then `scripts/start.sh` re-migrates and re-seeds. The script refuses unless `APP_ENV=dev` and the DB is `neetiitpro` or `neetiitpro_test`.

## 7. Backup and verified restore
```bash
bash scripts/backup.sh                           # backups/neetiitpro-<UTC time>.dump
bash scripts/restore.sh backups/<file>.dump      # restores into a SCRATCH db 'neetiitpro_restore_check' and prints row counts
```
Compare the printed counts with the live database, then drop the scratch DB. The script refuses to restore over `neetiitpro`.

## 8. Run the tests
```bash
java backend/Build.java test                     # 171 backend tests (uses database neetiitpro_test and wipes it)
# app must be running for browser tests:
cd tests/e2e && npm ci && npx playwright test    # 32 browser tests (start the app with AI_ENABLED=true AI_PROVIDER=extractive)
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
```bash
cd frontend/mobile && npm ci
EXPO_PUBLIC_API_URL=http://<your-computer-LAN-IP>:8080 npx expo start    # scan with Expo Go
```
Android emulator default is `http://10.0.2.2:8080`. A JavaScript bundle check (`npx expo export --platform android`) was executed; an APK build and device run were **not**. iOS needs macOS, Xcode and Apple signing: **not verified**.

## 11. Troubleshooting
| Symptom | Likely cause / safe fix |
|---|---|
| `connection refused` on 5432 | PostgreSQL not running. Unix: `sudo pg_ctlcluster 16 main start` (or `sudo systemctl start postgresql`). |
| "Backend exited during startup" | `tail .run/backend.log`. A message about an exam profile means a VERIFIED profile's rules changed in the seed: create a new profile version instead. |
| Port 8080 busy | set `PORT` in `.env`; `scripts/stop.sh` first. |
| Blank page at `/` | web not built: `cd frontend/web && npm run build`. |
| Tests fail with `refusing to reset a non-test database` | intended safety guard; point `DB_URL` at a database whose name contains `test`. |
| Login says too many failed attempts | wait 15 minutes. The limit is stored in the database (8 failures per email+address, 40 per address), so restarting does not reset it. |
