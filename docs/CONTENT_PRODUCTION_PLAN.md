# Academic content production plan (Phase 2 deliverable)

**Status: planning model with stated assumptions, not measured data.** Every number below is an assumption to be replaced with measurements from a real authoring pilot (target: 10 packages written by the staff who will do the work). Nothing here is a quote or a promise of delivery dates. The platform's 4 demo packages were written by an AI agent in minutes and say nothing about human throughput.

## 1. What is being produced
A **topic package** = plain explanation with labelled analogy, definitions, equations with units and assumptions, >=2 exact figures, >=3 worked examples, common mistakes, misconception check, recap, flashcards, recall check, and >=10 questions with distractor explanations, hints and full solutions. Practice depth beyond the first 10 questions is counted separately. Languages beyond English are counted separately. The number of packages N is **not known yet**: it comes from decomposing each human-verified official syllabus into topics (blocked until syllabus PDFs are extracted and reviewed, CUR-06).

## 2. Roles
| Role | Count (starting assumption) | Responsibility |
|---|---|---|
| Subject lead (Physics, Chemistry, Biology, Mathematics) | 4 | Owns scope, accuracy standard, final say on disputes; audits samples |
| Authors | 1 per ~150 packages per year | Write packages (workflow role CONTENT_AUTHOR) |
| Subject reviewers | >= 1 per 2 authors, different person from the author | Academic review (CONTENT_REVIEWER) |
| Independent solution verifier | part of reviewer pool | Re-solves every key and numeric answer without seeing the author's solution |
| Approver / rights officer | 1-2 | Publishes (CONTENT_APPROVER), confirms rights for any third-party material |
| Illustrator / figure specialist | 1 | Exact SVG/graph figures; alt text and units |
| Accessibility and language reviewers | 1 + translators per language | Alt text, equations, captions; Hindi/Telugu translation and review by different people |

## 3. Throughput model (assumptions A1-A7, hours per package)
| | Hours | Note |
|---|---|---|
| A1 Author writes package incl. figures | 12 (range 8-20) | |
| A2 Subject review | 4 | different person |
| A3 Independent solution verification | 2 | |
| A4 Approval and rights check | 0.5 | |
| A5 Extra practice questions: author / review | 0.40 / 0.15 per question | beyond the first 10 |
| A6 Translation per language: translate / review | 5 / 2 | different people |
| A7 Productive hours per full-time person-year | 1,400 | |

**Formula.** For N packages with Q extra questions each and L languages beyond English:
`hours = N x [ (A1 + A2 + A3 + A4) + Q x (0.40 + 0.15) + L x (5 + 2) ]`, and `people = hours / (A7 x years available)`.
Reviewer demand (the usual bottleneck) is `N x (A2 + A3 + Q x 0.15 + L x 2)`; reviewer capacity must be at least this, or publishing stalls.

**Illustration only (N is invented here):** N = 500, Q = 30, L = 0 gives 500 x (18.5 + 16.5) = 17,500 hours, about 12.5 person-years. With L = 2 add 7,000 hours. Review is 500 x (6 + 4.5) = 5,250 hours of that total. Cost = hours x loaded hourly rate, which depends on who is hired; no rupee figure is stated.

## 4. Workflow (implemented in the studio)
1. Author drafts (structured editor or authorised import) -> duplicate check runs on every question.
2. Author submits -> reviewer approves or requests changes with a written reason -> approver publishes. Nobody can review or publish their own work. Publishing is blocked while rights are unresolved.
3. Published items can be revised (a new draft) while learners keep the reviewed version; an approver can roll back to an earlier reviewed version with a recorded reason.
4. Learner reports (errata) go to a queue; the outcome note is shown to the reporter.
5. Translations are structure-locked to the English version, need a different human reviewer, and expire automatically when the English changes.

## 5. Quality gates (proposed; the thresholds need the academic lead's agreement)
- **G1 Rights:** every item ORIGINAL or LICENSED with a note on how rights were verified. Zero exceptions.
- **G2 Two-person academic review** recorded in the workflow history.
- **G3 Independent solution check** of every answer key before publishing.
- **G4 Sample audit:** a second subject expert audits at least 10% of each release batch, chosen at random. Proposed rule: a batch is held if the audit finds more than 1 substantive error per 100 audited items; all items by the affected author are re-reviewed.
- **G5 Accessibility:** alt text, units and symbols for every figure and equation; automated axe scan plus a manual screen-reader pass on a sample.
- **G6 Pilot evidence:** student sessions on a sample of packages; confusing items fixed before wide release.
- **G7 Errata SLA:** acknowledge learner reports within 2 working days and resolve or explain within 10 (proposed).
- **G8 Coverage honesty:** `GET /studio/dashboard` and `docs/CONTENT_COVERAGE.csv` report syllabus coverage and content coverage separately; a language is "covered" only for human-reviewed, current translations.

## 6. Sequencing
1. Verify syllabi and exam profiles (human). 2. Decompose into topics; set N. 3. Pilot 10 packages to measure A1-A7. 4. Replace assumptions; set staffing and dates. 5. Produce in tranches by subject, publish only after G1-G5. 6. Pilot with students (G6). 7. Add languages after the English tranche is stable.

## 7. Risks
Reviewer shortage (see reviewer demand), rights disputes on past papers and books, syllabus changes mid-production, key errors in numeric answers, translation quality for technical terms (glossary mitigates), reviewer fatigue (rotate and cap WIP).
