# Security review (Phase 8)

An internal review by the developer of the code as it stands, guided by the OWASP ASVS areas. **No external penetration test has been done.** Every finding marked fixed has a regression test.

## Findings in Phase 8 work (all fixed)

| # | Severity | Finding | Fix and test |
|---|---|---|---|
| F1 | High | New administrators were locked out in production: with two-step sign-in required, the MFA gate blocked the temporary-password change and the password gate blocked MFA set-up | Password change comes first, then enrolment. `BootstrapIT.withTheMfaPolicyOnANewAdmin...` (fails without the fix) |
| F2 | High | Coupons had no institute: one institute's admin could list another's codes, and any student could redeem another institute's 100%-off coupon | Coupons belong to an institute (V014). `BillingIT.couponsHaveLimits...` (north student refused) |
| F3 | High | A single-use coupon was checked at checkout but consumed only when the payment webhook arrived: the losing buyer's order was failed **after** paying (money taken without access, with a real provider) | Coupon reserved atomically at checkout, released when payment fails. `BillingIT.aSingleUseCouponIsReserved...`, `scripts/stress-billing.py` |
| F4 | Medium | Simultaneous identical checkouts (double-click, retry) sometimes returned HTTP 500 (no duplicate order thanks to the unique key) | Per-key advisory lock: the second request replays the first order. `stress-billing.py` (0 errors at 200 students x 3 simultaneous requests) |
| F5 | Medium | The sandbox sent its refund webhook inside the transaction holding the refund row lock: a deadlock that hung requests | Webhooks are sent after commit. `BillingIT.refundsFollow...` |
| F6 | Medium | Behind a reverse proxy every client has the proxy's address, so the per-address login limit would lock everyone out at once | `TRUSTED_PROXIES`; `X-Forwarded-For` believed only from a trusted peer, rightmost untrusted entry. `ObservabilityIT.forwardedForIsBelieved...` |
| F7 | Medium | Outside dev, checkout used the sandbox provider: orders nobody could pay, and a page that 404s | Checkout off unless a provider is named; unknown providers stop start-up. `BillingIT.withoutAConfiguredProvider...`, production boot check |
| F8 | Medium | Production had no way to create the first administrator except editing the database by hand | `CreateAdmin` tool with temporary password and forced change. `BootstrapIT` |
| F9 | Low | The retention purge (all institutes) was open to institute admins | Platform admin only. `PrivacyIT.retentionJob...` |
| F10 | Low | Erasure left copies of emails, meetings and preference rows | Added to erasure. `PrivacyIT.deletionNeedsInstituteApproval...` |
| F11 | Low | Demo institutes were created in production databases | Only with demo users (dev) |

## Follow-up changes (owner's decisions)

| # | Change | Test |
|---|---|---|
| F12 | Teachers added to the roles that must use two-step sign-in; one shared role list for the sign-in gate and the account page (they could have drifted apart) | AccountSecurityIT |
| F13 | Nothing can be sold outside development until tax treatment and each plan's price are confirmed by the platform admin; price and tax changes are audited | CommerceSetupIT |
| F14 | Minors without guardian consent are confined to their account pages where the policy is on; staff and parents are never affected | LegalIT |
| F15 | Admission notices: second-person check, mandatory https source, refusal of admission promises and of unofficial cut-off figures, look-alike domains not treated as official | NoticesIT |

## Review by area

| Area | State |
|---|---|
| Authentication | PBKDF2 password hashes; failure-only, database-backed throttling (per email+address and per address); opaque random session tokens stored hashed; HttpOnly SameSite=Strict cookie (Secure outside dev); bearer token only for the mobile client header. Two-step sign-in (TOTP, sealed secrets, replay protection, backup codes hashed, 5 wrong codes end the challenge) required for privileged roles outside dev. Reset links: random, hashed, single use, 30 min, 3 per hour, same answer for unknown addresses, all sessions signed out after reset |
| Authorisation | Role checks plus object checks on every route (AuthorizationIT and later ITs); institute isolation tested for attempts, doubts, coupons, refunds, privacy requests; parents only see approved-link children |
| Payments | Only a signed (HMAC-SHA256, 300 s tolerance) webhook can mark an order paid; amounts are checked against the order; events are idempotent by provider event id; refunds end access only when the provider confirms; no card data ever reaches NEETIITPro |
| Input and output | JSON only on mutations (CSRF defence with SameSite cookies), parameterised SQL throughout, size limits, photo validation, CSP `default-src 'self'`, `X-Frame-Options DENY`, `nosniff`, no-referrer |
| Secrets | From environment only; refuses to start without required secrets outside dev; `.env`/`prod.env` ignored by git; development secrets are published and must never be reused |
| Logging | Structured logs with request ids; passwords, tokens and codes never logged; metrics labels are route templates only |
| Privacy | docs/PRIVACY.md |
| AI | docs/AI.md: off by default, guardrails, budget, production evaluation gate |

## Open items (not fixed)

1. ~~Teachers not required to use two-step sign-in~~ **Resolved:** at the owner's request teachers are now required as well (AccountSecurityIT.teachersMustAlsoEnrol...).
2. Password reset and MFA alerts go to the **development outbox**; no real email provider, so nobody is actually alerted.
3. `/api/v1/dev/outbox` needs no sign-in **in development** (it exists only with `APP_ENV=dev`; checked in production mode).
4. No account lock-out notification, no device list with per-session revoke (only "sign out everywhere").
5. Sessions are not bound to device or address; the TTL is 12 h.
6. No dependency vulnerability scanning in CI (CI not running; vendored jars: Jackson, HikariCP, PostgreSQL JDBC, versions in THIRD_PARTY_LICENSES.md).
7. Backups are not encrypted by the scripts.
8. No rate limit on checkout or on the privacy export beyond authentication.
9. External penetration test and a review of the Caddy/Docker set-up on a real server.
