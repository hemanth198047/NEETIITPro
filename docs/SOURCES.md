# Sources register

Mirror of `content/seed/sources.json` / table `sources`. Status vocabulary: retrieval = NOT_RETRIEVED | RETRIEVED_PARTIAL | RETRIEVED; verification = UNVERIFIED | SECONDARY_ONLY | PARTIAL_OFFICIAL | VERIFIED_OFFICIAL (the last still needs a named human reviewer before a profile or syllabus node may be marked VERIFIED).

**No source has a SHA-256 checksum and none has a human reviewer.** The build sandbox could read official PDFs only as extracted text through a fetch tool, and could not download the binaries (`host_not_allowed` for `*.s3waas.gov.in`, `nta.ac.in`, `jeeadv.ac.in`). Compute checksums on an unrestricted machine and record them before verifying anything.

Retrieval date for all entries: 2026-10-02.

| ID | Title | Year | Retrieval | Verification | URL | Notes |
|---|---|---|---|---|---|---|
| SRC-JEEADV-2026-IB | JEE (Advanced) 2026 Information Brochure (English) | 2026 | RETRIEVED_PARTIAL | PARTIAL_OFFICIAL | https://jeeadv.ac.in/documents/IBEnglish_2026.pdf | Text extracted via web fetch tool (PDF text mode). Clauses 8-23 and Annexure-I Chemistry and Mathematics syllabi read in full; Physics syllabus text truncated after the 'Electricity and Magnetism' heading. SHA-256 not computed: the build sandbox cannot download the binary (domain not on its allow-list). Compute with scripts/verify-sources on a networked machine. Human reviewer approval pending. |
| SRC-JEEADV-2026-HOME | JEE (Advanced) 2026 official website home page (announcements) | 2026 | RETRIEVED | VERIFIED_OFFICIAL | https://jeeadv.ac.in/ | Confirms: exam held 17 May 2026; results 1 June 2026; brochure link; site still shows the 2026 cycle (no 2027 information published as of retrieval). |
| SRC-JEEADV-2027 | JEE (Advanced) 2027 Information Brochure | 2027 | NOT_RETRIEVED | UNVERIFIED | - | Not published as of retrieval date. Secondary sites expect IIT Delhi as organiser (unverified). |
| SRC-NEET-2026-NMC | Syllabus for NEET (UG)-2026, UGMEB, National Medical Commission (notice U-14023/19/NEET (UG Exam)/UGMEB) | 2026 | NOT_RETRIEVED | UNVERIFIED | https://www.nmc.org.in/MCIRest/open/getDocument?path=%2FDocuments%2FPublic%2FPortal%2FLatestNews%2FPublic+Notice_NEET_removed.pdf | URL returned HTTP 404 on retrieval date. Secondary reports (not authoritative) state NMC finalised the 2026 syllabus in Dec 2025, unchanged from 2025. Obtain the official PDF and record its checksum before verifying. |
| SRC-NEET-2027 | NEET (UG) 2027 syllabus and Information Bulletin | 2027 | NOT_RETRIEVED | UNVERIFIED | - | Not published as of retrieval date according to multiple secondary sources. |
| SRC-NEET-2026-PATTERN-SECONDARY | NEET (UG) exam pattern as reported by coaching websites | 2026 | RETRIEVED_PARTIAL | SECONDARY_ONLY | https://www.aakash.ac.in/neet-syllabus | Reports 180 compulsory questions for 720 marks (45 Physics, 45 Chemistry, 90 Biology). Must be confirmed from the NTA Information Bulletin. |
| SRC-JEEMAIN-2026-IB | Information Bulletin JEE (Main) 2026 | 2026 | RETRIEVED_PARTIAL | PARTIAL_OFFICIAL | https://cdnbbsr.s3waas.gov.in/s3f8e59f4b2fe7c5705bf878bbd494ccdf/uploads/2025/11/202511021649722475.pdf | Linked from jeemain.nta.nic.in/document/information-bulletin/. Text read via web fetch (PDF text mode): sections 2.1-2.6, 5.7, 5.8.4 and Appendix VII. No SHA-256: the build container cannot download from s3waas.gov.in. Syllabus PDF (uploads/2025/10/202510311323551056.pdf) not read. Human reviewer approval pending. |
| SRC-NEET-2026-IB | Information Bulletin NEET (UG)-2026 | 2026 | RETRIEVED_PARTIAL | PARTIAL_OFFICIAL | https://cdnbbsr.s3waas.gov.in/s37bc1ec1d9c3426357e69acd5bf320061/uploads/2026/02/202602231394640855.pdf | Linked from neet.nta.nic.in. Pages 1-44 read via web fetch: Chapter 4 (pattern, marking, mode, duration, media) and Chapter 8 (qualifying percentiles, tie-break). Appendix III syllabus not read. Official public notices on the same site record that the 03 May 2026 exam was followed by a re-examination on 21 June 2026. No SHA-256 (download blocked). Human reviewer approval pending. |
| SRC-JEEMAIN-2027 | JEE (Main) 2027 Information Bulletin | 2027 | NOT_RETRIEVED | UNVERIFIED | - | Secondary sources (Sept 2026) report the 2027 bulletin as not yet released; expected Oct-Nov 2026. |
| SRC-JEEMAIN-2026-PATTERN-SECONDARY | JEE Main pattern as reported by a preparation website | 2026 | RETRIEVED_PARTIAL | SECONDARY_ONLY | https://supertutor.in/resources/blog/jee-2027-vs-2026-changes/ | Reports 20 MCQs + 5 compulsory numerical questions per subject, 75 questions, 300 marks since 2025. Confirm from NTA bulletin. |

## Findings that changed earlier assumptions
- NEET-UG 2026 official bulletin: **180 compulsory questions / 720 marks / 180 minutes** (not the older 200-question/attempt-180 pattern still quoted on coaching sites).
- NEET 2026 was followed by a re-examination on 21 June 2026 per official public notices; this does not define 2027 rules.
- JEE Main 2026 Paper 1: 75 questions (20 MCQ + 5 numerical per subject), +4/-1 for both types; NTA score is a shift-wise percentile, which the platform never computes or estimates.
- JEE Main 2027 and NEET 2027 bulletins: not published as of 2026-10-02.
- JEE Advanced: question types and marking vary by paper and year; no scheme is applied until paper-specific instructions are extracted and reviewed.

## Rights register
Phase 1 contains no third-party text, questions, images or videos. All items have `rights_status = ORIGINAL`. The unresolved-rights queue is a Phase 2 feature (CNT-07).
