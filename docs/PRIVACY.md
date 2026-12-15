# Privacy and child consent: implementation review

**This is a technical description of what the software does, not legal advice and not a compliance claim.** Most learners are minors (typically 15-18). India's Digital Personal Data Protection Act, 2023 and its rules set specific duties for children's data (verifiable parental consent, no tracking or targeted advertising directed at children, among others). A qualified privacy professional must review the notices, the lawful basis, the retention periods and the consent flow **before any real learner's data is collected**. Until then, use only demo or consenting-adult test accounts.

## What is built (Phase 8)

| Mechanism | How it works | Evidence |
|---|---|---|
| Consent records | Each choice (terms, privacy notice, AI helpers, marketing) is stored with the notice version, time and who recorded it; withdrawal is a new record; the latest record wins | PrivacyIT, e2e |
| Guardian consent | Only a parent with an **approved** link to the student can record it (`POST /parent/children/{id}/consent`); the student sees it; a student cannot record it for themselves | PrivacyIT |
| Own-data export | `GET /me/export`: account, study profile, consents, practice, lesson progress, tests, plan, error notebook, doubts, AI replies, attendance, meetings, orders, security events, devices. Only the caller's rows; no password or MFA material; every export is audited | PrivacyIT (checks another person's email and id never appear), e2e downloads and reads the file |
| Erasure | Request by the person -> the **institute admin** approves or rejects -> erasure deletes learning data, consents, sessions, MFA, devices, doubts, meetings, settings and copies of emails sent to them; test results, orders and invoices stay attached to an account renamed "Erased user" with an unusable address and password | PrivacyIT, e2e |
| Limits on erasure | Administrator accounts cannot be erased this way; requests are visible only inside the person's institute; nobody approves their own | PrivacyIT |
| Retention job | Platform admin runs `POST /admin/retention/run` (screen: Platform). Periods below are **placeholders** | PrivacyIT |
| Minimisation already in place | No ranks, percentiles or streaks; no third-party trackers or ads in the web app; AI off by default, with the person able to opt out; metrics never carry ids or emails; reset answers never reveal whether an address exists | earlier phases, ObservabilityIT, AccountSecurityIT |

## Placeholder retention periods (to be confirmed)

| Data | Deleted after |
|---|---|
| Expired or revoked sessions | 30 days |
| Login-failure counters | 1 day |
| Password-reset links, MFA challenges | 1 day after expiry |
| Cached AI replies | 7 days |
| Development email outbox | 30 days |
| Delivered/failed notifications | 90 days |
| Security events, payment webhook log | 400 days |
| Learning data | until erasure is requested (no automatic expiry yet) |
| Orders, invoices, refunds | kept (tax law may require years; to be confirmed) |

The job is manual. Scheduling it daily is a deployment task.

## Open questions for the privacy review (decisions, not code)

1. Is guardian consent required before a minor can use the product at all? The software records it but **does not block** a minor without it. Blocking needs a reliable age field, which is not collected today.
2. Verifiable parental consent: the parent link is approved by the student and confirmed inside one institute. Is that verification enough, or is an institute-side check of the guardian needed?
3. Who decides erasure: the institute (as now), the person, or the guardian for a minor? The admin screen reminds the admin to confirm with the guardian, but the software does not enforce it.
4. Retention of tests, orders and invoices after erasure, and for how long.
5. Notice texts and versions (the app uses `draft-2026-10` as a placeholder version).
6. Processor agreements with the hosting, email, payment and (optional) AI providers; where data is stored.
7. Breach-notification procedure and the contact person.

## Not built

Age verification; automatic expiry of learning data; a data-protection-officer contact page; consent re-prompt when a notice version changes; erasure of the person's content inside other people's records (for example a teacher's reply that quotes them); backups are not rewritten after an erasure (they expire with the backup rotation; document this in the notice).
