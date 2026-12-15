# Briefing pack for the legal adviser and chartered accountant

**Purpose:** give your lawyer and CA, in one place, what NEETIITPro does with personal data and money, what the software already enforces, and which decisions it needs from them. **Nothing here is legal or tax advice, and no review has taken place.** The software was built so that their answers can be entered as settings without code changes.

## 1. The service in one paragraph

An online learning platform for NEET-UG and JEE students in India, mostly aged 15-18, used through coaching institutes. Students study lessons, practise, take tests, ask doubts; parents can link to their child with the child's approval; teachers and institute admins manage classes. Optional paid plans (sold by the platform, through an online payment provider) unlock offline downloads and an optional AI tutor; core learning is never paid-only.

## 2. Questions for the legal adviser (privacy, minors, consumer)

| # | Question | What the software does today | Setting to change after advice |
|---|---|---|---|
| L1 | Under the Digital Personal Data Protection Act, 2023 and its rules, what counts as verifiable consent of a parent or lawful guardian for our users? | A parent account must request a link, the student approves it, both are in the same institute; the parent then records consent | Process change if more is needed (for example an institute-side check of the guardian) |
| L2 | Must a minor be blocked until guardian consent is given? | Yes, when the policy is on (default outside development): students under 18 **or without a recorded date of birth** can only reach their account, approve a parent link, read notices, download or ask to delete their data | `GUARDIAN_CONSENT_FOR_MINORS` (true/false) |
| L3 | How should age be established? | The institute admin records the date of birth; no self-declaration | Process |
| L4 | Texts of Terms, Privacy notice, Guardian consent notice | Placeholders until published | Platform page -> Legal notices (link + version; publishing a new guardian version asks guardians for fresh consent) |
| L5 | Who may decide erasure of a minor's account, and what must be kept (tests, payments) and for how long? | Person asks -> institute admin approves -> learning data erased, account anonymised, orders/invoices kept without the name | Retention periods are placeholders (docs/PRIVACY.md) |
| L6 | Retention periods for each data type | Placeholders, manual job | Code constants today; to be made settings after advice |
| L7 | Processors: hosting, email, payment gateway, optional AI provider. Contracts, location of data | None contracted yet | Deployment choice |
| L8 | Advertising and tracking directed at children | None: no ads, no third-party trackers, no ranks or streaks | n/a |
| L9 | Admission notices: liability for errors; wording | Every notice needs a source, a second person's check with date, a disclaimer; promises of admission are refused; cut-off figures only from official sites | Wording of the disclaimer |
| L10 | Refund policy (consumer protection), and what we must show before purchase | Refund within a window (default 7 days) by request and institute approval; plans never renew by themselves | Window and wording |
| L11 | Breach notification procedure and contact person | Not defined | Runbook |

## 3. Questions for the chartered accountant (GST, invoicing)

| # | Question | What the software does | Where it is entered |
|---|---|---|---|
| T1 | Is the business required to register under GST (turnover thresholds, inter-state online supply)? | Two modes: *not registered* (receipts, no GST) or *registered* (tax invoices). Until one is confirmed, nothing can be sold outside development | Platform -> Tax (GST) |
| T2 | Correct SAC code and rate for the plans | Entered by the platform admin; the software checks only that the SAC has 6 digits starting with 99 and the rate is above 0 and at most 28% | Same |
| T3 | Place of supply for a consumer buying online | The buyer chooses their state at checkout; if they do not, the supplier's state is used. Same state: CGST + SGST (odd paisa to SGST); other state: IGST | Confirm the rule |
| T4 | Prices including or excluding GST | Only prices **including** GST are supported (what the buyer sees is what they pay) | Platform -> Plan prices |
| T5 | Invoice contents and numbering | Supplier legal name, address, GSTIN, SAC, rate, taxable value, tax split, place of supply; numbers `NP-YYYY-NNNNNN` from one running sequence (calendar year in the prefix, not the financial year) | Numbering format may need to change to financial-year series: tell us |
| T6 | Refunds | A full refund issues a credit note `CN-YYYY-NNNNNN` mirroring the invoice. Partial refunds are not supported | Confirm |
| T7 | Payment-gateway fees and their GST, TDS/TCS, e-invoicing thresholds | Not handled | Accounting process |
| T8 | Scholarships and 100% coupons (zero-value supplies) | A zero-value receipt is issued | Confirm |

## 4. What to enter once advice is received

1. Platform -> **Tax (GST)**: registration mode and, if registered, legal name, address, GSTIN, SAC, rate. Confirm.
2. Platform -> **Plan prices**: the real price of each plan (including GST). Confirm each.
3. Platform -> **Legal notices**: publish Terms, Privacy and Guardian notices (links to the reviewed texts) with versions.
4. Settings `GUARDIAN_CONSENT_FOR_MINORS` and the deployment items in docs/DEPLOYMENT.md.
5. Institute admins record students' dates of birth.

Every change above is written to the audit log with who made it and when.

## 5. Evidence available on request

docs/PRIVACY.md (data inventory and mechanisms), docs/SECURITY_REVIEW.md, docs/DATA_MODEL.md, the automated tests named there, and an export produced by `GET /api/v1/me/export` for a demo account.
