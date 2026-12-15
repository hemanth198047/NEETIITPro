# Pilot plan (proposal for the owner to adjust)

**Not started.** A pilot needs the owner's authorisation, a deployed staging or production server (docs/DEPLOYMENT.md), and the privacy review (docs/PRIVACY.md) completed **before** any minor's real data is used.

## Shape

- One partner institute, one or two classes, about 20-40 students, their parents and 2-4 teachers, for 6 weeks.
- Content: only what exists and is honestly labelled. Today that is 4 demo lessons and 40 demo questions, none expert-reviewed. **A content pilot needs reviewed content first** (docs/CONTENT_PRODUCTION_PLAN.md); without it, the pilot can only test the software (sign-in, classes, doubts, tests built by teachers from their own questions, planning, offline).
- Paid plans off (`entitlement_enforced = false`), payments off (`PAYMENT_PROVIDER=none`), AI off unless an evaluated provider is approved (docs/AI.md).

## Before week 1

1. Owner authorisation; signed agreement with the institute covering data handling, roles and erasure.
2. Reviewed privacy notice and guardian consent collected through the app (parent account, approved link, consent recorded).
3. Tax set-up and real prices entered (or plans kept free), reviewed legal notices published, students' dates of birth recorded (Platform and Billing pages; docs/LEGAL_REVIEW_PACK.md).
4. Server deployed, backups scheduled and one restore rehearsed on that server; metrics token set and someone watching alerts.
5. Accounts: `CreateAdmin` for the institute admin; the admin creates teachers, students and parents; temporary passwords handed over privately.
6. A support channel and a named person who responds within one working day.

## What to measure (descriptive, no rankings)

| Question | Measure |
|---|---|
| Can people get in and stay in? | sign-in success, password resets needed, MFA problems for staff, support tickets per user |
| Is it used? | weekly active students, lessons completed, practice answers per active student, plan items done vs overridden (with reasons) |
| Does the doubt service work? | first-response time vs the 24 h target, escalations, "helpful" ratings |
| Does it work on their phones and networks? | offline downloads and sync conflicts, request latency from metrics, crash reports from users |
| Is it accessible? | issues reported by students using larger text, high contrast or screen readers |
| Learning | only the four descriptive signals already built; **no claims of score improvement** from a 6-week pilot |

## Exit criteria for a wider launch (to agree with the owner)

No open high-severity security or privacy issue; restore rehearsed on the real server; doubt first-response within target for 90% of doubts; no data-loss incident; written feedback from teachers and parents reviewed; content reviewed for every advertised topic (Phase 9 gate).

## Stop conditions

Any data breach or suspected one; a guardian withdrawing consent (erase on request); repeated data-loss or sync errors; the institute asks to stop.
