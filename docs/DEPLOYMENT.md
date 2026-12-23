# Deployment (staging and production)

**Status: prepared, not performed.** Nothing has been deployed. Production deployment needs the owner's explicit authorisation and the dependencies listed at the end. The Docker files in `infra/prod/` were **never built or run** (the build sandbox has no Docker); what *was* run is listed under "What was verified".

## Layout

One server is enough for a pilot: PostgreSQL 16, the NEETIITPro server (Java 21), and Caddy in front for HTTPS.

| File | Purpose |
|---|---|
| `infra/prod/Dockerfile` | Builds the web app (Node 22), compiles the backend (`java backend/Build.java`), runs on a JRE as a non-root user with UTC forced and a readiness health check |
| `infra/prod/docker-compose.prod.yml` | `db` (no public port), `app`, `caddy` (ports 80/443, automatic certificates); Caddy has a fixed address so the app can trust its `X-Forwarded-For` |
| `infra/prod/Caddyfile` | TLS, HSTS, gzip, 12 MB body limit, hides `/api/v1/metrics` from the internet |
| `infra/prod/prod.env.example` | Every setting, with REQUIRED ones marked. Copy to `prod.env` on the server; never commit it |

## Settings that differ from development

| Setting | Production rule |
|---|---|
| `APP_ENV` | anything except `dev` (use `production` or `staging`). Turns on all the checks below |
| `DB_PASSWORD` | required; long random value |
| `MFA_ENCRYPTION_KEY` | required (16+ characters, use `openssl rand -base64 32`); the server **refuses to start** without it. Losing it makes every enrolled authenticator useless (people then need an admin reset) |
| `MFA_REQUIRED_FOR_PRIVILEGED` | defaults to `true` outside dev: institute admins, platform admins and content staff must use two-step sign-in |
| `PUBLIC_URL` | the https address; used in password-reset links |
| `PAYMENT_PROVIDER` | `none` (default outside dev: checkout answers 503 `PAYMENTS_NOT_CONFIGURED`), `sandbox` (staging rehearsal only, no money moves) or `razorpay` (Payment Links; needs `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` and `PAYMENT_WEBHOOK_SECRET` = the webhook secret set in the Razorpay dashboard, with the webhook pointed at `/api/v1/billing/webhook/razorpay`). Tested only against a fake server; use only with the owner's account and approval. Any other value stops the server |
| `PAYMENT_WEBHOOK_SECRET` | 16+ characters when a provider is set; without it webhooks answer 503 |
| `METRICS_TOKEN` | 16+ characters; without it `/api/v1/metrics` does not exist outside dev |
| `TRUSTED_PROXIES` | the proxy's address (set by the compose file). Only then is `X-Forwarded-For` believed; otherwise every user would share the proxy's address for rate limits |
| `SEED_DEMO_USERS` | must stay `false`; demo accounts and the two demo institutes are never created outside dev |
| `AI_*` | see docs/AI.md: a real model is refused without a passing evaluation report |
| `GUARDIAN_CONSENT_FOR_MINORS` | defaults to `true` outside dev: students under 18 or with no recorded date of birth need a linked parent's consent first. Set only on legal advice (docs/LEGAL_REVIEW_PACK.md) |
| `EMAIL_PROVIDER` | `dev` (default: nothing sent) or `smtp` with `SMTP_HOST`, `SMTP_PORT` (587), `SMTP_USER`, `SMTP_PASSWORD`, `EMAIL_FROM`, `SMTP_TLS` (`starttls` or `implicit`). **Without smtp, password-reset emails are not delivered** |
| `PUSH_PROVIDER` | `dev` or `expo` (optional `EXPO_ACCESS_TOKEN`); the app must be built with an EAS project id |
| `SMS_PROVIDER` | `dev` or `http` with `SMS_API_URL` (https), `SMS_API_KEY`, `SMS_SENDER`, `SMS_DLT_TEMPLATE_ID` (DLT registration is required in India) |
| `LIVE_PROVIDER` | `manual` (teachers paste links) or `jitsi` with `JITSI_BASE_URL` (https; ideally the institute's own Jitsi server with its own security settings) |
| `MEDIA_ORIGINS` | https origins lesson videos may come from, comma-separated; sent as the page's `media-src` and enforced when lessons are saved |
| `NOTIFY_EVERY_MINUTES` | background delivery interval (default 5; 0 = off; then only the admin "run" button delivers) |
| `SOURCE_MONITOR_HOURS` | re-check the official sources every N hours (empty = off); changes wait for an approver |
| Request sizes | Caddy allows 22 MB bodies; the app allows 21.5 MB for media uploads, 3 MB for doubts with a photo, 1 MB elsewhere (413 above) |
| Tax and prices | not settings but data: the platform admin enters them on the Platform page. Outside dev, checkout answers 503 `TAX_NOT_CONFIGURED` / `PRICE_NOT_CONFIRMED` until both are confirmed |

## Staging first

1. A separate server and database, `APP_ENV=staging`, `PAYMENT_PROVIDER=sandbox`, its own secrets (never shared with production).
2. Build and start: `docker compose -f infra/prod/docker-compose.prod.yml --env-file infra/prod/prod.env up -d --build`.
3. Create the first accounts (next section), sign in, enrol two-step sign-in, run the browser suite against it (`E2E_BASE_URL=https://staging... npx playwright test` after creating matching test accounts; the e2e clean-up refuses non-dev databases on purpose, so staging data must be reset by hand).
4. The sandbox payment page's buttons work only in `APP_ENV=dev`. On staging, rehearse payments by sending signed webhooks (format in docs/API.md, "Payments"); `scripts/stress-billing.py` shows how to sign them.

## First accounts on an empty database

Production starts with **no accounts**. On the server:

```
docker compose -f infra/prod/docker-compose.prod.yml --env-file infra/prod/prod.env run --rm --entrypoint java app \
  -Duser.timezone=UTC -cp "/app/classes:/app/lib/*" app.neetiitpro.tools.CreateAdmin platform ops@your-domain "Ops Name"
docker compose ... run --rm --entrypoint java app -Duser.timezone=UTC -cp "/app/classes:/app/lib/*" \
  app.neetiitpro.tools.CreateAdmin institute sunrise "Sunrise Coaching" owner@sunrise.example "Owner Name"
```

Each prints a temporary password **once**. After signing in, the platform admin enters the tax set-up, confirms each plan's price and publishes the reviewed legal notices (Platform page); institute admins record students' dates of birth. At first sign-in the person must change it, then (privileged roles) set up two-step sign-in before anything else works. The institute admin then creates teachers, students and parents from the Institute page. Duplicate slugs or emails are refused.

## Backup, restore and rollback

- **Backup:** `scripts/backup.sh` (or `pg_dump -Fc` inside the db container) before every upgrade and daily. Keep copies off the server; encrypt them (they contain minors' personal data).
- **Restore:** `scripts/restore.sh <dump> [scratch_db]` restores into a *scratch* database and prints row counts; it refuses the live name. Verify, then switch `DB_URL` deliberately.
- **Upgrade:** migrations run automatically at start-up, are checksummed and only ever added. Take a backup first.
- **Rollback of code:** start the previous image (`APP_VERSION=<previous tag>`). This works when the newer migrations only *added* things, which is true for V014. While rolled back to the Phase 7 image, two-step sign-in, password reset, billing and privacy screens are absent: two-step sign-in is **not enforced** during that time.
- **Rollback of data:** restore the pre-upgrade backup into a scratch database, verify, switch. Anything written after the backup is lost.
- **Targets (proposed, not agreed):** recovery point 24 h (daily backup), recovery time 1 h for a single server. To be confirmed by the owner.

## Monitoring

- `GET /api/v1/ready` (database reachable) and `/health` for the load balancer and Caddy.
- `GET /api/v1/metrics` with `Authorization: Bearer $METRICS_TOKEN`, in Prometheus format: requests and latency by route template and status class, login failures and rate limits, rejected webhooks, database pool use, notification queue, unpaid orders older than 1 h, open deletion requests. No ids or emails are ever labels.
- Logs are structured JSON on standard output (`docker compose logs app`), with request ids. Suggested alerts: 5xx rate, `neetiitpro_db_pool_waiting > 0` for 5 min, `login_rate_limited` spikes, `webhook_rejected` > 0, `deletion_requests_open` older than the promised response time.
- Not built: tracing, an error-reporting service, alert rules.

## What was verified (in the build sandbox, without Docker)

- Production mode (`APP_ENV=production`) refuses to start without `MFA_ENCRYPTION_KEY` and with an unknown `PAYMENT_PROVIDER`; seeds no demo users; `/metrics` returns 401 without the token and 200 with it; `/dev/outbox` returns 404; forgotten-password gives the same answer for unknown addresses.
- First-admin flow in production mode: `CreateAdmin` -> temporary password -> forced change -> forced MFA enrolment with a real TOTP code -> admin access -> next sign-in asks for the code. This rehearsal found and fixed a lock-out (the MFA gate blocked the password change).
- Backup (0.1 s), upgrade of a Phase 7 database by the Phase 8 server (V014 applied, data kept), code rollback to the real Phase 7 build on the upgraded database (works, 0 server errors), restore of the pre-upgrade backup into a scratch database (0.6 s) and Phase 7 running on it.

## Not verified / dependencies before production

Docker image build and compose start-up; Caddy certificates; a real staging server; a real payment provider and its webhooks; real email delivery; GST and tax set-up and real prices; legal review of privacy notices and minors' consent (docs/PRIVACY.md); an external security test; Windows PowerShell scripts; **the owner's authorisation**.
