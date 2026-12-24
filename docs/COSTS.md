# Cost assumptions (Phase 0 estimates - NOT quotes, NOT measured)

These are planning assumptions to be replaced by measured data. Prices change; verify with providers before budgeting.

| Item | Assumption | Basis |
|---|---|---|
| Hosting (pilot, <=500 registered students, <=50 concurrent) | one 2 vCPU / 4 GB app VM + managed PostgreSQL small tier + object storage | Phase 1 smoke on 1 vCPU served 10 concurrent clients at p95 <110 ms with a tiny dataset; **no capacity claim**, load test in Phase 3 |
| AI at runtime | **Zero in Phase 1** (feature absent). Phase 7 requires separately provisioned provider keys, quotas and budgets. Claude/Cursor/Codex development subscriptions are not production API credentials. | Spec §8 |
| Content production | dominant cost; needs subject authors and independent reviewers per subject | Phase 2 produces the plan (staffing, throughput per reviewer-hour, review cost, gates) |
| Payments, SMS, email, push, app-store accounts | vendor fees and legal/tax setup are release dependencies | Phase 8 built the seams with development adapters only. Expected cost drivers (to be quoted, not estimated here): payment gateway fee per transaction plus GST on fees; transactional email per message (reset links, alerts); push is free at the provider but needs FCM/APNs set-up; Apple Developer and Google Play account fees; a domain and TLS (Caddy uses free certificates) |
| Phase 8 single-server pilot | one VM running PostgreSQL, the app and Caddy (docs/DEPLOYMENT.md); daily off-server encrypted backups | Load rehearsal on 1 vCPU sustained ~490 requests/s of test traffic with 0 errors (docs/PERFORMANCE.md); a 2 vCPU / 4 GB VM is a reasonable pilot start, unverified |
| Professional reviews | Indian privacy/minor-consent law and app-store/payment policy review before launch | Spec §9 |
