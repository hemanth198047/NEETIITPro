# Launch quality and readiness (Phase 9)

NEETIITPro may advertise an exam as **complete** only when the Launch page (`/launch`, platform admin and approvers) says it is ready. Today every exam reports **not ready**: the software is built, the reviewed content is not.

## Scope (owner's decision)
NEET-UG 2027, JEE Main 2027 (Paper 1) and JEE Advanced 2027, each in **English, Hindi and Telugu** (`launch_scope`). Content source is decided **per exam and subject** (`content_sourcing`: our educators write, licensed content, AI drafts reviewed by educators, or mixed). All nine start as *Not decided*, which blocks readiness.

## Gates (`launch_gates`)
Proposed defaults (from `CONTENT_PRODUCTION_PLAN.md` section 5); they stay **PROPOSED** until the platform admin records that they were agreed with the academic lead:

| Gate | Default |
|---|---|
| Worked examples per objective | 3 |
| Practice questions per objective | 10 |
| Full mock tests per exam | 3 |
| Audit sample | 10% of published items |
| Substantive errors allowed per 100 audited items | 1 |
| Pilot learners per objective | 20 |
| Learners who may find an item unclear | 25% |

## What "ready" means for one exam
Exam level: the exam profile is VERIFIED; every syllabus node is verified by a person other than the importer, and the map is signed off (`SyllabusModule`, `CUR-09`); sourcing is decided for every subject; enough reviewed mock tests exist.

Each objective (syllabus leaf): mapped to at least one concept; a published, human-reviewed lesson whose rights are ORIGINAL or LICENSED and whose provenance is not DEMO; at least the gate's worked examples and questions, each question's key confirmed by a **blind** check by someone other than its author; a reviewed translation of the lesson and of the questions in every advertised language; enough pilot learners, with no more than the allowed share finding it unclear.

Plus attestations a person records with evidence (`launch_attestations`): backend tests, browser tests, manual accessibility pass with screen readers, external security test, legal review, CA tax review, pilot report, mobile device test. The software cannot produce these itself.

## Tools that feed the gates
- **Blind key check** (Quality checks → Key checks): a reviewer answers the question without seeing the key, hints or solution; a mismatch goes back to the author.
- **Question translations** with second-person approval, and lesson translations (Phase 2).
- **Sample audits**: a random sample at the gate's percentage, with findings graded and counted per 100 items.
- **Clarity signals** from learners ("Was this clear?") and the **pilot report** that lists gaps per objective.
- **Provenance** on every item (EDUCATOR_ORIGINAL, LICENSED, AI_DRAFT, DEMO); demo items never count.
- **Source monitoring** (`CUR-07`): changed official documents are staged for an approver.

## Public status
`GET /api/v1/launch/status` (shown to signed-in users) states plainly which exams are ready. Nothing may be advertised as complete while it says otherwise.

## Tests
`LaunchIT`, `QualityIT`, `SyllabusIT`, browser spec `quality-phase9.spec.ts`.
