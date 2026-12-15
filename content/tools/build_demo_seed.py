"""Builds content/seed from authored Python data (Phase 1 demo).

All lessons/questions here are ORIGINAL, AGENT-AUTHORED DEMO content. They are labelled
"academic review pending" and must be reviewed by qualified subject experts before any
production use. Re-run: python3 content/tools/build_demo_seed.py
"""
import json, os, sys
sys.path.insert(0, os.path.dirname(__file__))
import figures

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "seed"))
RETRIEVED = "2026-10-02"

def write(rel, data):
    p = os.path.join(ROOT, rel); os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        if isinstance(data, str): f.write(data)
        else: json.dump(data, f, ensure_ascii=False, indent=2); f.write("\n")

# ============================================================== sources & exam profiles
SOURCES = [
  {"id": "SRC-JEEADV-2026-IB", "title": "JEE (Advanced) 2026 Information Brochure (English)", "url": "https://jeeadv.ac.in/documents/IBEnglish_2026.pdf",
   "publisher": "IIT Roorkee, Organizing Institute, JEE (Advanced) 2026 (under JAB 2026)", "examCode": "JEE_ADVANCED", "editionYear": 2026,
   "retrievedOn": RETRIEVED, "sha256": None, "retrievalStatus": "RETRIEVED_PARTIAL", "verificationStatus": "PARTIAL_OFFICIAL",
   "extractionNotes": "Text extracted via web fetch tool (PDF text mode). Clauses 8-23 and Annexure-I Chemistry and Mathematics syllabi read in full; Physics syllabus text truncated after the 'Electricity and Magnetism' heading. SHA-256 not computed: the build sandbox cannot download the binary (domain not on its allow-list). Compute with scripts/verify-sources on a networked machine. Human reviewer approval pending."},
  {"id": "SRC-JEEADV-2026-HOME", "title": "JEE (Advanced) 2026 official website home page (announcements)", "url": "https://jeeadv.ac.in/",
   "publisher": "IIT Roorkee, Organizing Institute, JEE (Advanced) 2026", "examCode": "JEE_ADVANCED", "editionYear": 2026,
   "retrievedOn": RETRIEVED, "sha256": None, "retrievalStatus": "RETRIEVED", "verificationStatus": "VERIFIED_OFFICIAL",
   "extractionNotes": "Confirms: exam held 17 May 2026; results 1 June 2026; brochure link; site still shows the 2026 cycle (no 2027 information published as of retrieval)."},
  {"id": "SRC-JEEADV-2027", "title": "JEE (Advanced) 2027 Information Brochure", "url": None, "publisher": "JAB 2027 (organizing IIT not officially announced)",
   "examCode": "JEE_ADVANCED", "editionYear": 2027, "retrievedOn": RETRIEVED, "sha256": None, "retrievalStatus": "NOT_RETRIEVED",
   "verificationStatus": "UNVERIFIED", "extractionNotes": "Not published as of retrieval date. Secondary sites expect IIT Delhi as organiser (unverified)."},
  {"id": "SRC-NEET-2026-NMC", "title": "Syllabus for NEET (UG)-2026, UGMEB, National Medical Commission (notice U-14023/19/NEET (UG Exam)/UGMEB)",
   "url": "https://www.nmc.org.in/MCIRest/open/getDocument?path=%2FDocuments%2FPublic%2FPortal%2FLatestNews%2FPublic+Notice_NEET_removed.pdf",
   "publisher": "National Medical Commission (UGMEB)", "examCode": "NEET_UG", "editionYear": 2026, "retrievedOn": RETRIEVED, "sha256": None,
   "retrievalStatus": "NOT_RETRIEVED", "verificationStatus": "UNVERIFIED",
   "extractionNotes": "URL returned HTTP 404 on retrieval date. Secondary reports (not authoritative) state NMC finalised the 2026 syllabus in Dec 2025, unchanged from 2025. Obtain the official PDF and record its checksum before verifying."},
  {"id": "SRC-NEET-2027", "title": "NEET (UG) 2027 syllabus and Information Bulletin", "url": None, "publisher": "NMC / NTA", "examCode": "NEET_UG",
   "editionYear": 2027, "retrievedOn": RETRIEVED, "sha256": None, "retrievalStatus": "NOT_RETRIEVED", "verificationStatus": "UNVERIFIED",
   "extractionNotes": "Not published as of retrieval date according to multiple secondary sources."},
  {"id": "SRC-NEET-2026-PATTERN-SECONDARY", "title": "NEET (UG) exam pattern as reported by coaching websites", "url": "https://www.aakash.ac.in/neet-syllabus",
   "publisher": "Secondary (Aakash website; not authoritative)", "examCode": "NEET_UG", "editionYear": 2026, "retrievedOn": RETRIEVED, "sha256": None,
   "retrievalStatus": "RETRIEVED_PARTIAL", "verificationStatus": "SECONDARY_ONLY",
   "extractionNotes": "Reports 180 compulsory questions for 720 marks (45 Physics, 45 Chemistry, 90 Biology). Must be confirmed from the NTA Information Bulletin."},
  {"id": "SRC-JEEMAIN-2026-IB", "title": "Information Bulletin JEE (Main) 2026", "publisher": "National Testing Agency",
   "url": "https://cdnbbsr.s3waas.gov.in/s3f8e59f4b2fe7c5705bf878bbd494ccdf/uploads/2025/11/202511021649722475.pdf",
   "examCode": "JEE_MAIN_P1", "editionYear": 2026, "retrievedOn": RETRIEVED, "sha256": None,
   "retrievalStatus": "RETRIEVED_PARTIAL", "verificationStatus": "PARTIAL_OFFICIAL",
   "extractionNotes": "Linked from jeemain.nta.nic.in/document/information-bulletin/. Text read via web fetch (PDF text mode): sections 2.1-2.6, 5.7, 5.8.4 and Appendix VII. No SHA-256: the build container cannot download from s3waas.gov.in. Syllabus PDF (uploads/2025/10/202510311323551056.pdf) not read. Human reviewer approval pending."},
  {"id": "SRC-NEET-2026-IB", "title": "Information Bulletin NEET (UG)-2026", "publisher": "National Testing Agency (pattern per NMC letter CDN-20011/289/2024 dated 05.12.2025)",
   "url": "https://cdnbbsr.s3waas.gov.in/s37bc1ec1d9c3426357e69acd5bf320061/uploads/2026/02/202602231394640855.pdf",
   "examCode": "NEET_UG", "editionYear": 2026, "retrievedOn": RETRIEVED, "sha256": None,
   "retrievalStatus": "RETRIEVED_PARTIAL", "verificationStatus": "PARTIAL_OFFICIAL",
   "extractionNotes": "Linked from neet.nta.nic.in. Pages 1-44 read via web fetch: Chapter 4 (pattern, marking, mode, duration, media) and Chapter 8 (qualifying percentiles, tie-break). Appendix III syllabus not read. Official public notices on the same site record that the 03 May 2026 exam was followed by a re-examination on 21 June 2026. No SHA-256 (download blocked). Human reviewer approval pending."},
  {"id": "SRC-JEEMAIN-2027", "title": "JEE (Main) 2027 Information Bulletin", "url": None, "publisher": "National Testing Agency", "examCode": "JEE_MAIN_P1",
   "editionYear": 2027, "retrievedOn": RETRIEVED, "sha256": None, "retrievalStatus": "NOT_RETRIEVED", "verificationStatus": "UNVERIFIED",
   "extractionNotes": "Secondary sources (Sept 2026) report the 2027 bulletin as not yet released; expected Oct-Nov 2026."},
  {"id": "SRC-JEEMAIN-2026-PATTERN-SECONDARY", "title": "JEE Main pattern as reported by a preparation website", "url": "https://supertutor.in/resources/blog/jee-2027-vs-2026-changes/",
   "publisher": "Secondary (not authoritative)", "examCode": "JEE_MAIN_P1", "editionYear": 2026, "retrievedOn": RETRIEVED, "sha256": None,
   "retrievalStatus": "RETRIEVED_PARTIAL", "verificationStatus": "SECONDARY_ONLY",
   "extractionNotes": "Reports 20 MCQs + 5 compulsory numerical questions per subject, 75 questions, 300 marks since 2025. Confirm from NTA bulletin."},
]

UNVERIFIED = "SECONDARY_UNVERIFIED"
PROFILES = [
  {"id": "JEE_ADVANCED-2026", "examCode": "JEE_ADVANCED", "editionYear": 2026, "status": "DRAFT",
   "label": "JEE (Advanced) 2026: rules extracted from the official 2026 brochure; human review pending. 2027 rules are not yet published.",
   "sourceIds": ["SRC-JEEADV-2026-IB", "SRC-JEEADV-2026-HOME"],
   "rules": {
     "mode": "CBT", "languages": ["en", "hi"], "englishPrevails": True,
     "papers": [
       {"id": "P1", "durationMin": 180, "sections": ["PHYSICS", "CHEMISTRY", "MATHEMATICS"]},
       {"id": "P2", "durationMin": 180, "sections": ["PHYSICS", "CHEMISTRY", "MATHEMATICS"]}],
     "bothPapersCompulsory": True,
     "questionTypesAndMarking": {"status": "DISCLOSED_AT_EXAM",
        "note": "Brochure clause 17: marking scheme is given in the instructions at the time of the exam and negative marks may apply to some questions. Enter per-paper schemes from each year's actual instructions; never reuse one fixed scheme."},
     "droppedQuestionPolicy": "Full marks to all candidates for a dropped question.",
     "unattemptedReviewMarked": "Marked-for-review questions without an answer are not evaluated; answered + marked are evaluated.",
     "timerEndsExam": True,
     "aggregation": "Subject marks = Paper 1 part + Paper 2 part; aggregate = sum of Physics, Chemistry, Mathematics.",
     "tieBreak": ["Higher positive marks", "Higher Mathematics marks", "Higher Physics marks", "Same rank"],
     "rankListMinimumPercent": {"CRL": {"eachSubject": 10.0, "aggregate": 35.0}, "GEN-EWS": {"eachSubject": 9.0, "aggregate": 31.5},
        "OBC-NCL": {"eachSubject": 9.0, "aggregate": 31.5}, "SC": {"eachSubject": 5.0, "aggregate": 17.5}, "ST": {"eachSubject": 5.0, "aggregate": 17.5},
        "CRL-PwD": {"eachSubject": 5.0, "aggregate": 17.5}, "preparatory": {"eachSubject": 2.5, "aggregate": 8.75}},
     "compensatoryTimeMinutesPerPaper": {"eligible": "PwD (>=40%) or <40% disability with difficulty in writing, with form", "minutes": 60},
     "fieldVerification": "EXTRACTED_FROM_OFFICIAL_BROCHURE_PENDING_HUMAN_REVIEW"}},
  {"id": "NEET_UG-2026", "examCode": "NEET_UG", "editionYear": 2026, "status": "DRAFT",
   "label": "NEET (UG) 2026: DRAFT. Rules extracted from the official NTA bulletin text; human review pending. 2027 rules not published. Not an official simulation.",
   "sourceIds": ["SRC-NEET-2026-IB", "SRC-NEET-2026-NMC", "SRC-NEET-2026-PATTERN-SECONDARY"],
   "rules": {"mode": "PEN_AND_PAPER_OMR", "sitting": "single day, single shift", "durationMin": 180,
     "sections": [{"subject": "PHYSICS", "questions": 45, "marks": 180}, {"subject": "CHEMISTRY", "questions": 45, "marks": 180},
                  {"subject": "BIOLOGY", "questions": 90, "marks": 360, "note": "Botany & Zoology; the bulletin gives one combined count"}],
     "questionCount": 180, "allCompulsory": True, "maxMarks": 720, "questionTypes": ["SINGLE"],
     "scheme": {"id": "NEET_UG-2026-bulletin", "label": "+4 correct / -1 incorrect / 0 unanswered (bulletin Ch.4 s.3)",
                "rules": {"SINGLE": {"correct": "4", "wrong": "-1", "unanswered": "0"}}},
     "keyAnomalyPolicy": "More than one correct option: +4 to those marking any correct option. All options correct: +4 to all who attempted. No correct option / wrong / dropped question: +4 to all who appeared.",
     "languages": 13, "englishPrevails": True, "compensatoryTime": "60 minutes for eligible PwD/PwBD candidates",
     "qualifyingPercentile": {"GEN_EWS": 50, "SC_ST_OBC": 40, "PwBD_GEN_EWS": 45, "PwBD_SC_ST_OBC": 40},
     "tieBreak": ["Biology marks", "Chemistry marks", "Physics marks", "lower incorrect:correct ratio overall", "... Biology", "... Chemistry", "... Physics", "random process with independent expert committee"],
     "events": ["03 May 2026 exam followed by re-examination on 21 June 2026 (official public notices)"],
     "fieldVerification": "EXTRACTED_FROM_OFFICIAL_BULLETIN_PENDING_HUMAN_REVIEW"}},
  {"id": "JEE_MAIN_P1-2026", "examCode": "JEE_MAIN_P1", "editionYear": 2026, "status": "DRAFT",
   "label": "JEE (Main) Paper 1 2026: DRAFT. Rules extracted from the official NTA bulletin text; human review pending. The 2027 bulletin is not yet published. Not an official simulation.",
   "sourceIds": ["SRC-JEEMAIN-2026-IB", "SRC-JEEMAIN-2026-PATTERN-SECONDARY"],
   "rules": {"mode": "CBT", "sessions": 2, "durationMin": 180, "durationMinPwDScribe": 240,
     "sections": [{"subject": s, "sectionA_MCQ": 20, "sectionB_numerical": 5, "marks": 100} for s in ("MATHEMATICS", "PHYSICS", "CHEMISTRY")],
     "questionCount": 75, "maxMarks": 300, "questionTypes": ["SINGLE", "NUMERIC"],
     "numericAnswer": "integer entered on a virtual keypad; answer rounded off to the nearest integer",
     "scheme": {"id": "JEE_MAIN_P1-2026-bulletin", "label": "+4 / -1 / 0 for MCQ and numerical (bulletin 2.4)",
                "rules": {"SINGLE": {"correct": "4", "wrong": "-1", "unanswered": "0"}, "NUMERIC": {"correct": "4", "wrong": "-1", "unanswered": "0"}}},
     "keyAnomalyPolicy": "MCQ with more than one correct option: +4 to those marking any correct option; all correct: +4 to all who attempted; dropped: +4 to all in the shift.",
     "scoreReporting": "NTA score = shift-wise percentile of the raw score to 7 decimals; best of the two session totals is used. The platform reports raw marks only and never estimates NTA scores or ranks.",
     "tieBreak": ["NTA score Mathematics", "NTA score Physics", "NTA score Chemistry", "lower incorrect:correct ratio overall", "... Mathematics", "... Physics", "... Chemistry", "same rank"],
     "advancedEligibility": "top 2,50,000 Paper 1 candidates (all categories), subject to other conditions",
     "fieldVerification": "EXTRACTED_FROM_OFFICIAL_BULLETIN_PENDING_HUMAN_REVIEW"}},
]

CONCEPTS = {
 "concepts": [
  {"code": "PHY.KIN.MOTION_1D", "subject": "PHYSICS", "title": "Motion in a straight line with constant acceleration"},
  {"code": "PHY.KIN.PROJECTILE", "subject": "PHYSICS", "title": "Projectile motion"},
  {"code": "MATH.TRIG.RATIOS", "subject": "MATHEMATICS", "title": "Trigonometric ratios and identities (basic)"},
  {"code": "CHEM.ATOM.MASS", "subject": "CHEMISTRY", "title": "Atomic and molecular mass"},
  {"code": "CHEM.MOLE.STOICH", "subject": "CHEMISTRY", "title": "Mole concept, stoichiometry and limiting reagent"},
  {"code": "BIO.BRIDGE.CELL9", "subject": "BIOLOGY", "title": "Bridge (Class 9): the cell as the basic unit of life"},
  {"code": "BIO.CELL.STRUCTURE", "subject": "BIOLOGY", "title": "Cell: structure of prokaryotic and eukaryotic cells"},
  {"code": "MATH.BRIDGE.POLY10", "subject": "MATHEMATICS", "title": "Bridge (Class 10): polynomials and factorisation"},
  {"code": "MATH.ALG.QUADRATIC", "subject": "MATHEMATICS", "title": "Quadratic equations"}],
 "prerequisites": [
  {"concept": "PHY.KIN.PROJECTILE", "requires": "PHY.KIN.MOTION_1D"},
  {"concept": "PHY.KIN.PROJECTILE", "requires": "MATH.TRIG.RATIOS"},
  {"concept": "CHEM.MOLE.STOICH", "requires": "CHEM.ATOM.MASS"},
  {"concept": "BIO.CELL.STRUCTURE", "requires": "BIO.BRIDGE.CELL9"},
  {"concept": "MATH.ALG.QUADRATIC", "requires": "MATH.BRIDGE.POLY10"}]}

# ============================================================== syllabus maps
def jee_adv_syllabus():
    src = "SRC-JEEADV-2026-IB"; nodes = []
    def subj(code, title, verification):
        nodes.append({"id": f"JA26-{code}", "parentId": None, "level": "SUBJECT", "subject": code, "title": title, "ordinal": 0, "verification": verification, "sourceId": src})
    chem = ["General topics", "States of Matter: Gases and Liquids", "Atomic Structure", "Chemical Bonding and Molecular Structure",
            "Chemical Thermodynamics", "Chemical and Ionic Equilibrium", "Electrochemistry", "Chemical Kinetics", "Solid State", "Solutions",
            "Surface Chemistry", "Classification of Elements and Periodicity in Properties", "Hydrogen", "s-Block Elements", "p-Block Elements",
            "d-Block Elements", "f-Block Elements", "Coordination Compounds", "Isolation of Metals", "Principles of Qualitative Analysis",
            "Environmental Chemistry", "Basic Principles of Organic Chemistry", "Alkanes", "Alkenes and Alkynes", "Benzene", "Phenols",
            "Alkyl Halides", "Alcohols", "Ethers", "Aldehydes and Ketones", "Carboxylic Acids", "Amines", "Haloarenes", "Biomolecules",
            "Polymers", "Chemistry in Everyday Life", "Practical Organic Chemistry"]
    maths = ["Sets, Relations and Functions", "Algebra", "Matrices", "Probability and Statistics", "Trigonometry", "Analytical Geometry",
             "Differential Calculus", "Integral Calculus", "Vectors"]
    phys = ["General", "Mechanics", "Thermal Physics", "Electricity and Magnetism"]
    concept_for = {("CHEMISTRY", "General topics"): ["CHEM.MOLE.STOICH"], ("MATHEMATICS", "Algebra"): ["MATH.ALG.QUADRATIC"],
                   ("PHYSICS", "Mechanics"): ["PHY.KIN.PROJECTILE"], ("MATHEMATICS", "Trigonometry"): ["MATH.TRIG.RATIOS"]}
    subj("CHEMISTRY", "Chemistry", "EXTRACTED_PENDING_REVIEW"); subj("MATHEMATICS", "Mathematics", "EXTRACTED_PENDING_REVIEW")
    subj("PHYSICS", "Physics (unit list incomplete: brochure text truncated after Electricity and Magnetism)", "UNVERIFIED_PARTIAL")
    for code, lst in (("CHEMISTRY", chem), ("MATHEMATICS", maths), ("PHYSICS", phys)):
        for i, t in enumerate(lst, 1):
            n = {"id": f"JA26-{code[:4]}-U{i:02d}", "parentId": f"JA26-{code}", "level": "UNIT", "subject": code, "title": t, "ordinal": i,
                 "verification": "UNVERIFIED_PARTIAL" if code == "PHYSICS" else "EXTRACTED_PENDING_REVIEW", "sourceId": src}
            if (code, t) in concept_for: n["concepts"] = concept_for[(code, t)]
            nodes.append(n)
    return {"profileId": "JEE_ADVANCED-2026", "depth": "UNIT headings only; topic/objective extraction pending (Phase 2)", "nodes": nodes}

def partial_unverified(profile, prefix, rows, src):
    nodes = []
    for subj in sorted({r[0] for r in rows}):
        nodes.append({"id": f"{prefix}-{subj}", "parentId": None, "level": "SUBJECT", "subject": subj, "title": subj.title(), "ordinal": 0, "verification": "UNVERIFIED_PARTIAL", "sourceId": src})
    for i, (subj, title, concept) in enumerate(rows, 1):
        nodes.append({"id": f"{prefix}-{subj[:4]}-X{i:02d}", "parentId": f"{prefix}-{subj}", "level": "UNIT", "subject": subj,
                      "title": title + " (title unverified; demo mapping only)", "ordinal": i, "verification": "UNVERIFIED_PARTIAL", "sourceId": src, "concepts": [concept]})
    return {"profileId": profile, "depth": "PARTIAL, UNVERIFIED: only units needed for the Phase 1 demo; official document not retrieved", "nodes": nodes}

# ============================================================== content helpers
def eq(latex, plain, symbols, assumptions=None):
    return {"type": "equation", "latex": latex, "plain": plain, "symbols": [{"symbol": s, "meaning": m, "unit": u} for s, m, u in symbols], "assumptions": assumptions or []}
def p(t): return {"type": "p", "text": t}
def analogy(t): return {"type": "analogy", "text": t, "label": "Analogy: a thinking aid, not a scientific statement"}
def defn(term, t): return {"type": "definition", "term": term, "text": t}
def fig(fid): return {"type": "figure", "figureId": fid}
def ex(title, problem, steps, answer): return {"type": "example", "title": title, "problem": problem, "steps": steps, "answer": answer}
def mistake(m, fix): return {"type": "mistake", "mistake": m, "fix": fix}
def check(prompt, answer): return {"type": "check", "prompt": prompt, "answer": answer}
def deriv(title, steps): return {"type": "derivation", "title": title, "steps": steps}
def lst(items): return {"type": "list", "items": items}
ALL_MODES = ["quick", "standard", "deep"]; STD = ["standard", "deep"]; DEEP = ["deep"]

def single(qid, stem, options, correct, hints, solution, diff, secs, level="UNDERSTAND"):
    return {"id": qid, "version": 1, "qtype": "SINGLE", "stem": stem,
            "options": [{"id": o[0], "text": o[1], **({"whyWrong": o[2]} if o[0] != correct else {})} for o in options],
            "answerKey": {"correct": [correct]}, "hints": hints, "solution": solution, "difficulty": diff, "expectedTimeSec": secs, "cognitiveLevel": level}
def multi(qid, stem, options, correct, hints, solution, diff, secs, level="ANALYSE"):
    return {"id": qid, "version": 1, "qtype": "MULTI", "stem": stem,
            "options": [{"id": o[0], "text": o[1], **({"whyWrong": o[2]} if o[0] not in correct else {})} for o in options],
            "answerKey": {"correct": correct}, "hints": hints, "solution": solution, "difficulty": diff, "expectedTimeSec": secs, "cognitiveLevel": level}
def numeric(qid, stem, value, abs_tol, hints, solution, diff, secs, level="APPLY"):
    return {"id": qid, "version": 1, "qtype": "NUMERIC", "stem": stem, "answerKey": {"value": str(value), "absTol": str(abs_tol)},
            "hints": hints, "solution": solution, "difficulty": diff, "expectedTimeSec": secs, "cognitiveLevel": level}

# ============================================================== PHYSICS: projectile motion
physics = {"lesson": {"id": "lesson-phy-projectile", "version": 1, "subject": "PHYSICS", "conceptCode": "PHY.KIN.PROJECTILE",
  "title": "Projectile Motion",
  "body": {
   "objectives": ["Resolve a launch velocity into horizontal and vertical components.", "Use the time of flight, maximum height and range formulas, and state when they apply.",
                  "Explain why the horizontal velocity stays constant while the vertical velocity changes.", "Solve horizontal-launch problems from a height."],
   "prerequisites": [{"conceptCode": "PHY.KIN.MOTION_1D", "title": "Equations of motion with constant acceleration"}, {"conceptCode": "MATH.TRIG.RATIOS", "title": "sin, cos and sin 2θ = 2 sin θ cos θ"}],
   "sections": [
    {"id": "idea", "title": "The big idea", "modes": ALL_MODES, "blocks": [
      p("A projectile is an object that, after launch, moves under gravity alone. If we ignore air resistance, the only force is its weight, so the acceleration is g, straight down, at every instant."),
      p("Split the motion into two independent straight-line motions: horizontally there is no acceleration, so the horizontal velocity never changes; vertically the motion is uniformly accelerated with acceleration g downward. Time is the only quantity the two motions share."),
      analogy("Imagine two shadows of the ball: one on the floor, sliding at a steady speed, and one on a wall, rising and falling like a ball thrown straight up. The real ball is just both shadows at the same moment.")]},
    {"id": "defs", "title": "Definitions", "modes": STD, "blocks": [
      defn("Projectile", "An object moving under the influence of gravity alone after being given an initial velocity."),
      defn("Angle of projection (θ)", "The angle between the initial velocity and the horizontal."),
      defn("Time of flight (T)", "Total time the projectile stays in the air before returning to its launch level."),
      defn("Maximum height (H)", "Greatest vertical height above the launch level."),
      defn("Horizontal range (R)", "Horizontal distance travelled when the projectile returns to its launch level.")]},
    {"id": "equations", "title": "Equations", "modes": ALL_MODES, "blocks": [
      eq("x = (u\\cos\\theta)\\,t,\\qquad y = (u\\sin\\theta)\\,t - \\tfrac12 g t^2", "x = (u cos θ) t ;  y = (u sin θ) t − ½ g t²",
         [("x, y", "horizontal and vertical displacement from the launch point", "m"), ("u", "launch speed", "m/s"), ("θ", "angle of projection above horizontal", "degree or rad"),
          ("g", "magnitude of acceleration due to gravity", "m/s²"), ("t", "time since launch", "s")],
         ["Air resistance is negligible.", "g is constant in magnitude and direction (small heights, flat Earth approximation).", "Upward is taken as positive y."]),
      eq("T = \\dfrac{2u\\sin\\theta}{g},\\qquad H = \\dfrac{u^2\\sin^2\\theta}{2g},\\qquad R = \\dfrac{u^2\\sin 2\\theta}{g}", "T = 2u sin θ / g ;  H = u² sin² θ / (2g) ;  R = u² sin 2θ / g",
         [("T", "time of flight", "s"), ("H", "maximum height", "m"), ("R", "horizontal range", "m")],
         ["Valid only when the projectile lands at the same level it was launched from."]),
      p("Dimensional check: u²/g has dimensions (L²T⁻²)/(LT⁻²) = L, a length, matching H and R. u/g has dimensions T, matching the time of flight.")]},
    {"id": "figures", "title": "Pictures of the motion", "modes": ALL_MODES, "blocks": [fig("fig-phy-traj"), fig("fig-phy-comp")]},
    {"id": "derivation", "title": "Deeper: deriving T, H and R", "modes": DEEP, "blocks": [
      deriv("From the component equations", [
        "Vertical velocity: v_y = u sin θ − g t. At the top v_y = 0, so t_top = u sin θ / g.",
        "By symmetry for a level landing, T = 2 t_top = 2u sin θ / g.",
        "Height: H = (u sin θ) t_top − ½ g t_top² = u² sin² θ / g − u² sin² θ / (2g) = u² sin² θ / (2g).",
        "Range: R = (u cos θ) T = 2u² sin θ cos θ / g = u² sin 2θ / g.",
        "Eliminating t from x and y gives y = x tan θ − g x² / (2u² cos² θ), a parabola."])]},
    {"id": "examples", "title": "Worked examples", "modes": STD, "blocks": [
      ex("Example 1: all three quantities", "A ball is launched at 20 m/s at 30° above the horizontal on level ground. Take g = 10 m/s². Find T, H and R.",
         ["Components: u cos 30° = 20 × 0.866 = 17.32 m/s; u sin 30° = 20 × 0.5 = 10 m/s.", "T = 2 × 10 / 10 = 2 s.",
          "H = (10)² / (2 × 10) = 5 m.", "R = u² sin 60° / g = 400 × 0.866 / 10 ≈ 34.6 m (equivalently 17.32 m/s × 2 s)."],
         "T = 2 s, H = 5 m, R ≈ 34.6 m"),
      ex("Example 2: horizontal launch from a cliff", "A stone is thrown horizontally at 15 m/s from the top of a 45 m high cliff. Take g = 10 m/s². Find the time to reach the ground, the horizontal distance and the impact speed.",
         ["Initial vertical velocity is 0. Vertical: 45 = ½ × 10 × t², so t² = 9 and t = 3 s.", "Horizontal distance = 15 × 3 = 45 m.",
          "At impact v_x = 15 m/s and v_y = g t = 30 m/s downward.", "Speed = √(15² + 30²) = √1125 ≈ 33.5 m/s."],
         "3 s, 45 m, about 33.5 m/s"),
      ex("Example 3: complementary angles", "With u = 20 m/s and g = 10 m/s², compare launches at 30° and 60°.",
         ["Range uses sin 2θ: sin 60° = sin 120°, so both ranges are 400 × 0.866 / 10 ≈ 34.6 m.",
          "Heights differ: H(30°) = 400 × 0.25 / 20 = 5 m; H(60°) = 400 × 0.75 / 20 = 15 m.",
          "Times differ: T(30°) = 2 s; T(60°) = 2 × 20 × 0.866 / 10 ≈ 3.46 s."],
         "Same range, but the 60° launch goes three times higher and stays longer in the air.")]},
    {"id": "mistakes", "title": "Common mistakes", "modes": ALL_MODES, "blocks": [
      mistake("Saying the velocity is zero at the highest point.", "Only the vertical component is zero there; the horizontal component u cos θ is still present."),
      mistake("Using R = u² sin 2θ / g for a launch from a height.", "That formula assumes landing at the launch level. For other cases, solve the vertical motion for t first."),
      mistake("Mixing up sin and cos when resolving.", "The component next to the angle (adjacent) uses cos. With θ measured from the horizontal, horizontal = u cos θ.")]},
    {"id": "misconception", "title": "Misconception check", "modes": STD, "blocks": [
      check("At the top of its path, is the projectile's acceleration zero?", "No. The acceleration is g downward at every point, including the top. Only the vertical velocity is momentarily zero.")]},
    {"id": "recap", "title": "Recap", "modes": ALL_MODES, "blocks": [lst([
      "Horizontal: constant velocity u cos θ. Vertical: constant acceleration g downward.",
      "T = 2u sin θ / g, H = u² sin² θ / (2g), R = u² sin 2θ / g (level ground, no air resistance).",
      "Maximum range at 45°; angles θ and 90° − θ give equal ranges."])]}],
   "recallCheck": {"prompt": "Without looking back: which quantity stays constant throughout projectile motion (no air resistance)?",
     "options": [{"id": "A", "text": "The speed"}, {"id": "B", "text": "The horizontal component of velocity"}, {"id": "C", "text": "The vertical component of velocity"}, {"id": "D", "text": "The height"}],
     "correct": "B", "explanation": "With no horizontal force, the horizontal velocity u cos θ never changes. Speed changes because the vertical component changes."},
   "flashcards": [{"front": "Time of flight (level ground)", "back": "T = 2u sin θ / g"}, {"front": "Maximum height", "back": "H = u² sin² θ / (2g)"},
                  {"front": "Range", "back": "R = u² sin 2θ / g; maximum at θ = 45°"}, {"front": "Acceleration at the top", "back": "g, downward (never zero)"}]}},
 "questions": [
  single("q-phy-01", "A projectile moves without air resistance. At the highest point of its path, which statement is correct?",
     [("A", "Velocity and acceleration are both zero.", "Acceleration is g downward everywhere; only the vertical velocity is zero at the top."),
      ("B", "Velocity is zero but acceleration is g downward.", "The horizontal velocity u cos θ is still present at the top."),
      ("C", "Velocity is horizontal and acceleration is g downward."),
      ("D", "Velocity and acceleration are both horizontal.", "Gravity always acts vertically downward, so the acceleration cannot be horizontal.")],
     "C", ["What happens to the vertical component of velocity at the top?", "Is there any horizontal force to change u cos θ?"],
     "At the top the vertical velocity is zero, leaving only the horizontal component, so velocity is horizontal. Gravity still acts, so acceleration is g downward.", 1, 40),
  numeric("q-phy-02", "A ball is projected at 20 m/s at 30° above the horizontal on level ground (g = 10 m/s², no air resistance). Find the time of flight in seconds.", 2, 0.01,
     ["T = 2u sin θ / g.", "sin 30° = 0.5."], "T = 2 × 20 × 0.5 / 10 = 2 s.", 1, 60),
  numeric("q-phy-03", "For the same ball (20 m/s at 30°, g = 10 m/s²), find the maximum height in metres.", 5, 0.01,
     ["H = u² sin² θ / (2g).", "u sin θ = 10 m/s."], "H = (10)² / (2 × 10) = 5 m.", 1, 60),
  single("q-phy-04", "For a fixed launch speed on level ground (no air resistance), which angle of projection gives the maximum range?",
     [("A", "30°", "sin 60° ≈ 0.87 < 1, so the range is not maximum."), ("B", "45°"), ("C", "60°", "sin 120° ≈ 0.87 < 1; same range as 30°."), ("D", "90°", "A vertical launch has zero horizontal range.")],
     "B", ["R = u² sin 2θ / g.", "When is sin 2θ largest?"], "R is maximum when sin 2θ = 1, i.e. 2θ = 90°, so θ = 45°.", 1, 30, "REMEMBER"),
  single("q-phy-05", "Two projectiles have the same launch speed. One is launched at angle θ. At which other angle will the second have the same horizontal range (level ground)?",
     [("A", "2θ", "sin 4θ is generally not equal to sin 2θ."), ("B", "90° − θ"), ("C", "180° − θ", "That angle points backwards; it is not a meaningful projection angle here."), ("D", "θ/2", "sin θ is generally not equal to sin 2θ.")],
     "B", ["Range depends on sin 2θ.", "sin(180° − x) = sin x."], "sin 2(90° − θ) = sin(180° − 2θ) = sin 2θ, so complementary angles give equal ranges.", 2, 45),
  numeric("q-phy-06", "A stone is thrown horizontally at 10 m/s from a height of 20 m (g = 10 m/s²). How far from the base (horizontal distance, in metres) does it land?", 20, 0.01,
     ["Initial vertical velocity is zero.", "First find the time from 20 = ½ g t²."], "t = √(2 × 20 / 10) = 2 s; distance = 10 × 2 = 20 m.", 2, 75),
  multi("q-phy-07", "For a projectile with no air resistance, which quantities remain constant during the flight? Select all that apply.",
     [("A", "Horizontal component of velocity"), ("B", "Vertical component of velocity", "It decreases by g every second (changes sign at the top)."),
      ("C", "Acceleration"), ("D", "Speed", "Speed changes because the vertical component changes.")],
     ["A", "C"], ["Which forces act after launch?", "Which components does that force affect?"],
     "Only gravity acts, so acceleration is constant (g downward) and the horizontal velocity is unchanged. The vertical component, and therefore the speed, vary.", 2, 60),
  single("q-phy-08", "If the launch speed of a projectile is doubled at the same angle (level ground), the horizontal range becomes:",
     [("A", "the same", "R depends on u²."), ("B", "2 times", "R is proportional to u², not u."), ("C", "4 times"), ("D", "½ times", "Increasing u increases R.")],
     "C", ["R = u² sin 2θ / g."], "R ∝ u², so doubling u multiplies R by 2² = 4.", 2, 40),
  numeric("q-phy-09", "A projectile is launched at 30 m/s at 53° to the horizontal on level ground. Take sin 53° = 0.8, cos 53° = 0.6 and g = 10 m/s². Find the horizontal range in metres.", 86.4, 0.05,
     ["R = u² sin 2θ / g.", "sin 2θ = 2 sin θ cos θ."], "sin 2θ = 2 × 0.8 × 0.6 = 0.96. R = 900 × 0.96 / 10 = 86.4 m.", 3, 90),
  single("q-phy-10", "Neglecting air resistance, the path of a projectile launched at an angle is a:",
     [("A", "straight line", "The vertical displacement depends on t², so the path curves."), ("B", "circle", "No centripetal constraint acts; the equation is quadratic in x."),
      ("C", "parabola"), ("D", "hyperbola", "y = x tan θ − g x² / (2u² cos² θ) is quadratic in x.")],
     "C", ["Eliminate t between x = (u cos θ) t and y = (u sin θ) t − ½ g t²."], "Eliminating t gives y = x tan θ − g x²/(2u² cos² θ), which is a parabola.", 1, 30, "REMEMBER")]}

# ============================================================== CHEMISTRY: mole concept
chemistry = {"lesson": {"id": "lesson-chem-mole", "version": 1, "subject": "CHEMISTRY", "conceptCode": "CHEM.MOLE.STOICH",
  "title": "Mole Concept, Stoichiometry and Limiting Reagent",
  "body": {
   "objectives": ["Convert between mass, amount (moles), number of particles and gas volume.", "Use balanced equations to relate amounts of reactants and products.",
                  "Identify the limiting reagent and calculate the amount of product and leftover reactant.", "Calculate molarity and distinguish it from molality."],
   "prerequisites": [{"conceptCode": "CHEM.ATOM.MASS", "title": "Atomic and molecular masses"}],
   "sections": [
    {"id": "idea", "title": "The big idea", "modes": ALL_MODES, "blocks": [
      p("Atoms are far too small to count one by one, so chemists count them in fixed-size bundles called moles. One mole contains 6.022 × 10²³ entities (the Avogadro number)."),
      p("A balanced equation tells you the ratio in which particles react, and therefore the ratio in which moles react. Mass ratios are different, because different molecules have different masses."),
      analogy("A mole is like a 'dozen' for atoms: a dozen eggs and a dozen watermelons have the same count but very different masses.")]},
    {"id": "defs", "title": "Definitions", "modes": STD, "blocks": [
      defn("Mole (mol)", "The SI unit of amount of substance; one mole contains exactly 6.02214076 × 10²³ elementary entities."),
      defn("Molar mass (M)", "Mass of one mole of a substance, in g/mol. Numerically equal to the relative atomic or molecular mass."),
      defn("Limiting reagent", "The reactant that is completely consumed first; it decides how much product can form."),
      defn("Molarity (M)", "Moles of solute per litre of solution (mol/L)."),
      defn("Molality (m)", "Moles of solute per kilogram of solvent (mol/kg). It does not change with temperature, because masses do not.")]},
    {"id": "equations", "title": "Equations", "modes": ALL_MODES, "blocks": [
      eq("n = \\dfrac{m}{M},\\qquad N = n\\,N_A", "n = m / M ;  N = n × N_A",
         [("n", "amount of substance", "mol"), ("m", "mass", "g"), ("M", "molar mass", "g/mol"), ("N", "number of particles", "(count)"), ("N_A", "Avogadro constant, 6.022 × 10²³", "mol⁻¹")]),
      eq("\\text{Molarity} = \\dfrac{n_{\\text{solute}}}{V_{\\text{solution}}\\,(\\text{L})}", "Molarity = moles of solute / volume of solution in litres",
         [("n", "moles of solute", "mol"), ("V", "volume of solution (not solvent)", "L")], ["Volume is the final volume of the whole solution."]),
      eq("V = n\\,V_m", "V = n × V_m", [("V_m", "molar volume of an ideal gas at the stated conditions", "L/mol")],
         ["Ideal-gas behaviour.", "V_m depends on temperature and pressure: 22.7 L/mol at 273.15 K and 1 bar; 22.4 L/mol at 273.15 K and 1 atm. Always use the value for the stated conditions."])]},
    {"id": "figures", "title": "Pictures", "modes": ALL_MODES, "blocks": [fig("fig-chem-molemap"), fig("fig-chem-limiting")]},
    {"id": "derivation", "title": "Deeper: a systematic limiting-reagent test", "modes": DEEP, "blocks": [
      deriv("Divide by coefficients", ["For aA + bB → products, compute n_A / a and n_B / b.", "The smaller ratio identifies the limiting reagent.",
        "Product amount = (smaller ratio) × (product coefficient).", "This works for any number of reactants and avoids guessing."])]},
    {"id": "examples", "title": "Worked examples", "modes": STD, "blocks": [
      ex("Example 1: mass to moles to molecules", "How many moles and how many molecules are present in 36 g of water? (H = 1, O = 16)",
         ["M(H₂O) = 2 × 1 + 16 = 18 g/mol.", "n = 36 / 18 = 2 mol.", "N = 2 × 6.022 × 10²³ = 1.2044 × 10²⁴ molecules."], "2 mol; 1.2044 × 10²⁴ molecules"),
      ex("Example 2: limiting reagent", "4 g of H₂ reacts with 16 g of O₂: 2H₂ + O₂ → 2H₂O. Find the limiting reagent, the mass of water formed and the reactant left over.",
         ["n(H₂) = 4 / 2 = 2 mol; n(O₂) = 16 / 32 = 0.5 mol.", "Divide by coefficients: H₂: 2/2 = 1; O₂: 0.5/1 = 0.5. O₂ has the smaller ratio, so O₂ is limiting.",
          "0.5 mol O₂ uses 1 mol H₂ and forms 1 mol H₂O = 18 g.", "H₂ left = 2 − 1 = 1 mol = 2 g."], "O₂ is limiting; 18 g water; 2 g H₂ left"),
      ex("Example 3: molarity", "4 g of NaOH is dissolved in water to make 250 mL of solution. Find the molarity. (Na = 23, O = 16, H = 1)",
         ["M(NaOH) = 23 + 16 + 1 = 40 g/mol, so n = 4 / 40 = 0.1 mol.", "Volume of solution = 250 mL = 0.250 L.", "Molarity = 0.1 / 0.250 = 0.4 mol/L."], "0.4 M")]},
    {"id": "mistakes", "title": "Common mistakes", "modes": ALL_MODES, "blocks": [
      mistake("Comparing masses of reactants to find the limiting reagent.", "Compare moles divided by stoichiometric coefficients, never masses."),
      mistake("Dividing by the volume of solvent when calculating molarity.", "Molarity uses the total volume of solution."),
      mistake("Using 22.4 L/mol without checking conditions.", "Molar volume depends on T and p; use the value for the stated conditions.")]},
    {"id": "misconception", "title": "Misconception check", "modes": STD, "blocks": [
      check("In a reaction, is the reactant present in the smaller mass always the limiting reagent?", "No. 16 g of O₂ (0.5 mol) is limiting against 4 g of H₂ (2 mol) in 2H₂ + O₂ → 2H₂O. Compare moles scaled by coefficients.")]},
    {"id": "recap", "title": "Recap", "modes": ALL_MODES, "blocks": [lst([
      "Convert everything to moles first: n = m/M, N = n N_A.", "Balanced equations give mole ratios, not mass ratios.",
      "Limiting reagent: smallest n/coefficient.", "Molarity per litre of solution; molality per kg of solvent."])]}],
   "recallCheck": {"prompt": "Without looking back: which reactant is limiting when 2 mol H₂ is mixed with 2 mol O₂ for 2H₂ + O₂ → 2H₂O?",
     "options": [{"id": "A", "text": "H₂"}, {"id": "B", "text": "O₂"}, {"id": "C", "text": "Neither; they are in the exact ratio"}, {"id": "D", "text": "Cannot be decided without masses"}],
     "correct": "A", "explanation": "n/coefficient: H₂ = 2/2 = 1, O₂ = 2/1 = 2. H₂ has the smaller value, so H₂ runs out first."},
   "flashcards": [{"front": "n from mass", "back": "n = m / M"}, {"front": "Avogadro constant", "back": "6.022 × 10²³ mol⁻¹"},
                  {"front": "Limiting reagent test", "back": "Smallest (moles ÷ coefficient)"}, {"front": "Molarity vs molality", "back": "mol per L of solution vs mol per kg of solvent"}]}},
 "questions": [
  numeric("q-chem-01", "How many moles of CO₂ are present in 88 g of CO₂? (C = 12, O = 16)", 2, 0.001,
     ["Find the molar mass of CO₂ first.", "n = m / M."], "M(CO₂) = 12 + 2 × 16 = 44 g/mol; n = 88 / 44 = 2 mol.", 1, 45),
  single("q-chem-02", "How many molecules are present in 0.5 mol of O₂? (N_A = 6.022 × 10²³ mol⁻¹)",
     [("A", "6.022 × 10²³", "That is one mole, not half a mole."), ("B", "3.011 × 10²³"), ("C", "1.2044 × 10²⁴", "That is two moles."), ("D", "6.022 × 10²³ × 32", "Multiplying by molar mass gives no meaningful count.")],
     "B", ["N = n × N_A."], "N = 0.5 × 6.022 × 10²³ = 3.011 × 10²³ molecules.", 1, 30, "APPLY"),
  numeric("q-chem-03", "Find the molar mass of H₂SO₄ in g/mol. (H = 1, S = 32, O = 16)", 98, 0.01,
     ["Add the atomic masses with their counts."], "2 × 1 + 32 + 4 × 16 = 98 g/mol.", 1, 40),
  single("q-chem-04", "For 2H₂ + O₂ → 2H₂O, 2 mol of H₂ is mixed with 2 mol of O₂. Which is the limiting reagent?",
     [("A", "H₂"), ("B", "O₂", "2 mol O₂ would need 4 mol H₂; only 2 mol H₂ is available, so O₂ is in excess."),
      ("C", "Both are consumed exactly", "The required ratio is 2:1, but the mixture is 1:1."), ("D", "Water", "Water is a product, not a reagent.")],
     "A", ["Divide each amount by its coefficient.", "The smaller value is limiting."], "H₂: 2/2 = 1; O₂: 2/1 = 2. H₂ has the smaller ratio, so it is limiting; 1 mol of O₂ remains.", 2, 60),
  numeric("q-chem-05", "In the previous reaction (2 mol H₂ with 2 mol O₂, 2H₂ + O₂ → 2H₂O), how many moles of water form?", 2, 0.001,
     ["The limiting reagent decides the product.", "Mole ratio H₂ : H₂O = 2 : 2."], "H₂ is limiting; 2 mol H₂ gives 2 mol H₂O.", 2, 45),
  numeric("q-chem-06", "5.85 g of NaCl is dissolved to make 500 mL of solution. Find the molarity (mol/L). (Na = 23, Cl = 35.5)", 0.2, 0.001,
     ["M(NaCl) = 58.5 g/mol.", "Convert 500 mL to litres."], "n = 5.85 / 58.5 = 0.1 mol; molarity = 0.1 / 0.5 = 0.2 M.", 2, 60),
  multi("q-chem-07", "Which of the following correspond to exactly 1 mole of the stated entity? Select all that apply. (H = 1, O = 16)",
     [("A", "6.022 × 10²³ atoms of carbon"), ("B", "12 g of carbon-12"), ("C", "18 g of water molecules"), ("D", "1 g of hydrogen gas (H₂)", "M(H₂) = 2 g/mol, so 1 g is 0.5 mol.")],
     ["A", "B", "C"], ["Check each against n = m/M or N = n N_A.", "Careful: hydrogen gas is diatomic."],
     "A: N_A atoms is 1 mol. B: 12 g of ¹²C is 1 mol (M = 12 g/mol). C: 18 g of H₂O is 1 mol. D: 1 g of H₂ is 0.5 mol.", 2, 60),
  single("q-chem-08", "Why is molality preferred over molarity when temperature changes?",
     [("A", "Molality uses the volume of solvent, which is fixed.", "Molality uses mass of solvent, not volume."),
      ("B", "Molality depends only on masses, which do not change with temperature."),
      ("C", "Molarity cannot be measured experimentally.", "Molarity is routinely measured."),
      ("D", "Molality is always numerically larger than molarity.", "Their relative sizes depend on the solution; this is not the reason.")],
     "B", ["What does each definition put in the denominator?", "What happens to a liquid's volume when it is heated?"],
     "Molality = mol solute / kg solvent. Masses do not change with temperature, while volumes (used in molarity) expand or contract.", 2, 45),
  numeric("q-chem-09", "What is the percentage by mass of oxygen in water? Give your answer to two decimal places. (H = 1, O = 16)", 88.89, 0.02,
     ["Mass percent = (mass of O in one mole / molar mass) × 100."], "16 / 18 × 100 = 88.89%.", 1, 45),
  single("q-chem-10", "A compound contains 40.0% C, 6.7% H and 53.3% O by mass. What is its empirical formula? (C = 12, H = 1, O = 16)",
     [("A", "CHO", "The H count is wrong: the mole ratio is 1 : 2 : 1."), ("B", "CH₂O"), ("C", "C₂H₄O", "The C : O ratio must be 1 : 1."), ("D", "CH₄O", "The H : C ratio is 2, not 4.")],
     "B", ["Assume 100 g and convert each mass to moles.", "Divide by the smallest number of moles."],
     "C: 40/12 = 3.33; H: 6.7/1 = 6.7; O: 53.3/16 = 3.33. Ratio 1 : 2 : 1, so the empirical formula is CH₂O.", 3, 90, "APPLY")]}

# ============================================================== BIOLOGY: cell structure
biology = {"lesson": {"id": "lesson-bio-cell", "version": 1, "subject": "BIOLOGY", "conceptCode": "BIO.CELL.STRUCTURE",
  "title": "Cell: The Unit of Life (Structure)",
  "body": {
   "objectives": ["State the cell theory and who contributed to it.", "Distinguish prokaryotic and eukaryotic cells.",
                  "Identify major organelles and their functions from a labelled diagram.", "Trace the path of a secretory protein through the endomembrane system."],
   "prerequisites": [{"conceptCode": "BIO.BRIDGE.CELL9", "title": "Class 9 bridge: cells, organelles, plant vs animal cells"}],
   "sections": [
    {"id": "idea", "title": "The big idea", "modes": ALL_MODES, "blocks": [
      p("All living organisms are made of cells, and every cell arises from a pre-existing cell. Cells come in two basic designs: prokaryotic cells, which have no membrane-bound nucleus or organelles, and eukaryotic cells, which divide their interior into membrane-bound compartments."),
      p("Compartments let a eukaryotic cell run different chemistry in different places: proteins are made on ribosomes, modified in the ER and Golgi, and digested in lysosomes, while aerobic respiration happens in mitochondria."),
      analogy("A eukaryotic cell is a little like a factory with separate rooms: an office holding the blueprints (nucleus), assembly lines (ER), a packing and dispatch room (Golgi) and power plants (mitochondria). Real cells are not designed and the rooms are dynamic, so treat this only as a memory aid.")]},
    {"id": "defs", "title": "Definitions", "modes": STD, "blocks": [
      defn("Cell theory", "All living organisms are composed of cells and products of cells (Schleiden and Schwann); all cells arise from pre-existing cells, 'omnis cellula-e cellula' (Rudolf Virchow)."),
      defn("Prokaryotic cell", "A cell without a membrane-bound nucleus; its DNA lies in the nucleoid region. Example: bacteria."),
      defn("Eukaryotic cell", "A cell with a membrane-bound nucleus and membrane-bound organelles. Examples: plant, animal, fungal and protist cells."),
      defn("Fluid mosaic model", "Model of membrane structure (Singer and Nicolson, 1972): a quasi-fluid lipid bilayer in which proteins can move laterally."),
      defn("Svedberg unit (S)", "A sedimentation coefficient measuring how fast a particle settles in a centrifuge; it depends on size and shape, so S values are not additive.")]},
    {"id": "figures", "title": "Labelled diagrams", "modes": ALL_MODES, "blocks": [fig("fig-bio-animal"), fig("fig-bio-prokaryote")]},
    {"id": "organelles", "title": "Organelles and functions", "modes": ALL_MODES, "blocks": [lst([
      "Nucleus: double membrane (nuclear envelope with pores); contains chromatin and nucleolus (site of ribosomal RNA synthesis).",
      "Mitochondria: double membrane; inner membrane folded into cristae; site of aerobic respiration; contain their own circular DNA and 70S ribosomes.",
      "Rough ER: ribosomes on its surface; synthesis and secretion of proteins. Smooth ER: major site of lipid (including steroid) synthesis.",
      "Golgi apparatus: packaging of materials; important site of formation of glycoproteins and glycolipids.",
      "Lysosomes: membrane-bound vesicles of hydrolytic enzymes that are optimally active at acidic pH.",
      "Ribosomes: not membrane-bound; 80S in the eukaryotic cytoplasm (60S + 40S subunits); 70S in prokaryotes (50S + 30S).",
      "Plant cells additionally have a cell wall, plastids and a large central vacuole; centrioles are typically absent in higher plant cells."])]},
    {"id": "deep", "title": "Deeper: why 60S + 40S = 80S", "modes": DEEP, "blocks": [
      p("Sedimentation rate depends on mass and on shape (through friction). When two subunits combine, the assembled particle is more compact than the two separate pieces, so its sedimentation coefficient is less than the arithmetic sum: 60S + 40S gives 80S, and 50S + 30S gives 70S.")]},
    {"id": "examples", "title": "Worked examples", "modes": STD, "blocks": [
      ex("Example 1: classify a cell", "A cell has a cell wall, 70S ribosomes, circular DNA in a nucleoid and no membrane-bound organelles. What type of cell is it?",
         ["No nuclear membrane: DNA lies in a nucleoid, so it is not eukaryotic.", "70S ribosomes and the absence of membrane-bound organelles match prokaryotes.",
          "A cell wall alone does not decide the type, because plant and fungal cells also have walls."], "A prokaryotic cell, for example a bacterium."),
      ex("Example 2: trace a secretory protein", "List the route of a protein that a pancreatic cell secretes.",
         ["Synthesised on ribosomes attached to the rough ER and enters the ER lumen.", "Carried in vesicles to the cis face of the Golgi apparatus.",
          "Modified and packaged as it moves to the trans face.", "Released in secretory vesicles that fuse with the plasma membrane (exocytosis)."], "RER → Golgi (cis to trans) → secretory vesicles → plasma membrane"),
      ex("Example 3: reading S values", "A student adds 50S and 30S and concludes the bacterial ribosome is 80S. Correct the reasoning.",
         ["S measures sedimentation rate, which depends on both size and shape.", "Assembled particles are more compact, so S values do not add.",
          "The intact bacterial ribosome sediments at 70S."], "70S, because Svedberg units are not additive")]},
    {"id": "mistakes", "title": "Common mistakes", "modes": ALL_MODES, "blocks": [
      mistake("Calling ribosomes membrane-bound organelles.", "Ribosomes have no membrane; that is why prokaryotes have them too."),
      mistake("Adding Svedberg values (60S + 40S = 100S).", "S values are not additive; the eukaryotic ribosome is 80S."),
      mistake("Saying prokaryotes have no DNA because they lack a nucleus.", "They have DNA in the nucleoid, often with plasmids.")]},
    {"id": "misconception", "title": "Misconception check", "modes": STD, "blocks": [
      check("Does every cell with a cell wall belong to a plant?", "No. Bacteria and fungi also have cell walls, with different chemical composition.")]},
    {"id": "recap", "title": "Recap", "modes": ALL_MODES, "blocks": [lst([
      "Cell theory: Schleiden and Schwann; Virchow added that cells arise from pre-existing cells.", "Prokaryotes: nucleoid, 70S ribosomes, no membrane-bound organelles.",
      "Double-membrane: nucleus, mitochondria, chloroplasts.", "Secretory route: RER → Golgi → vesicles → plasma membrane."])]}],
   "recallCheck": {"prompt": "Without looking back: which organelle is the main site of aerobic respiration?",
     "options": [{"id": "A", "text": "Golgi apparatus"}, {"id": "B", "text": "Lysosome"}, {"id": "C", "text": "Mitochondrion"}, {"id": "D", "text": "Smooth ER"}],
     "correct": "C", "explanation": "Mitochondria are the sites of aerobic respiration; the Krebs cycle runs in the matrix and the electron transport chain on the inner membrane."},
   "flashcards": [{"front": "Eukaryotic ribosome", "back": "80S (60S + 40S)"}, {"front": "Prokaryotic ribosome", "back": "70S (50S + 30S)"},
                  {"front": "Omnis cellula-e cellula", "back": "Rudolf Virchow"}, {"front": "Fluid mosaic model", "back": "Singer and Nicolson, 1972"}]}},
 "questions": [
  single("q-bio-01", "Which organelle is the site of aerobic respiration in eukaryotic cells?",
     [("A", "Golgi apparatus", "The Golgi packages and modifies materials."), ("B", "Mitochondrion"), ("C", "Lysosome", "Lysosomes contain hydrolytic enzymes for digestion."), ("D", "Ribosome", "Ribosomes synthesise proteins.")],
     "B", ["Think of the organelle with cristae."], "Mitochondria carry out aerobic respiration (Krebs cycle in the matrix, electron transport on the inner membrane).", 1, 30, "REMEMBER"),
  single("q-bio-02", "The 80S ribosome of a eukaryotic cytoplasm is made of which two subunits?",
     [("A", "50S + 30S", "Those form the 70S prokaryotic ribosome."), ("B", "60S + 40S"), ("C", "40S + 40S", "The two subunits are of different sizes."), ("D", "60S + 20S", "The small subunit is 40S.")],
     "B", ["S values are not simply added."], "Eukaryotic cytoplasmic ribosomes are 80S, formed from 60S and 40S subunits.", 1, 30, "REMEMBER"),
  multi("q-bio-03", "Which of the following are bounded by a double membrane? Select all that apply.",
     [("A", "Nucleus"), ("B", "Mitochondrion"), ("C", "Chloroplast"), ("D", "Lysosome", "Lysosomes are bounded by a single membrane.")],
     ["A", "B", "C"], ["Recall the nuclear envelope.", "Which organelles have their own DNA and ribosomes?"],
     "The nuclear envelope, mitochondria and chloroplasts each have two membranes; lysosomes have one.", 2, 45),
  single("q-bio-04", "The fluid mosaic model of the plasma membrane was proposed by:",
     [("A", "Schleiden and Schwann", "They proposed the cell theory."), ("B", "Singer and Nicolson"), ("C", "Robert Hooke", "Hooke described cells in cork in 1665."), ("D", "Rudolf Virchow", "Virchow proposed that cells arise from pre-existing cells.")],
     "B", ["The model dates from 1972."], "Singer and Nicolson proposed the fluid mosaic model in 1972.", 1, 25, "REMEMBER"),
  single("q-bio-05", "Which of the following is absent in a prokaryotic cell?",
     [("A", "Ribosomes", "Prokaryotes have 70S ribosomes."), ("B", "Plasma membrane", "All cells have a plasma membrane."),
      ("C", "Membrane-bound nucleus"), ("D", "DNA", "Prokaryotic DNA lies in the nucleoid.")],
     "C", ["'Pro-karyon' means 'before nucleus'."], "Prokaryotes lack a membrane-bound nucleus; their DNA is in the nucleoid.", 1, 30, "REMEMBER"),
  single("q-bio-06", "An important site for the formation of glycoproteins and glycolipids is the:",
     [("A", "Golgi apparatus"), ("B", "Smooth ER", "Smooth ER is the main site of lipid synthesis."), ("C", "Lysosome", "Lysosomes digest macromolecules."), ("D", "Nucleolus", "The nucleolus synthesises ribosomal RNA.")],
     "A", ["Which organelle modifies and packages products from the ER?"], "The Golgi apparatus is an important site for forming glycoproteins and glycolipids.", 2, 30, "REMEMBER"),
  single("q-bio-07", "'Omnis cellula-e cellula' (all cells arise from pre-existing cells) was stated by:",
     [("A", "Matthias Schleiden", "Schleiden worked on plant cells for the cell theory."), ("B", "Theodor Schwann", "Schwann extended the cell theory to animals."),
      ("C", "Rudolf Virchow"), ("D", "Robert Brown", "Brown described the nucleus.")],
     "C", ["This modified the original cell theory in 1855."], "Rudolf Virchow (1855) explained that cells divide and new cells form from pre-existing cells.", 1, 25, "REMEMBER"),
  multi("q-bio-08", "Which features are characteristic of plant cells but generally absent from animal cells? Select all that apply.",
     [("A", "Cell wall"), ("B", "Plastids"), ("C", "Large central vacuole"), ("D", "Centrioles", "Centrioles occur in animal cells and are typically absent in higher plant cells.")],
     ["A", "B", "C"], ["Compare the two diagrams of plant and animal cells."], "Plant cells have a cell wall, plastids and a large central vacuole; centrioles are characteristic of animal cells.", 2, 45),
  single("q-bio-09", "The main function of the smooth endoplasmic reticulum is:",
     [("A", "Protein synthesis", "That is the rough ER, which carries ribosomes."), ("B", "Lipid synthesis"), ("C", "Aerobic respiration", "That happens in mitochondria."), ("D", "Ribosomal RNA synthesis", "That happens in the nucleolus.")],
     "B", ["Smooth ER has no ribosomes."], "Smooth ER is the major site of lipid synthesis; in animal cells steroidal hormones are made there.", 1, 25, "REMEMBER"),
  single("q-bio-10", "Lysosomal hydrolytic enzymes are optimally active at:",
     [("A", "acidic pH"), ("B", "neutral pH", "The lysosome interior is kept acidic."), ("C", "alkaline pH", "Lysosomal enzymes are acid hydrolases."), ("D", "any pH equally", "Enzyme activity depends strongly on pH.")],
     "A", ["They are called acid hydrolases."], "Lysosomal enzymes (lipases, proteases, carbohydrases) are optimally active at acidic pH.", 2, 25, "REMEMBER")]}

# ============================================================== MATHEMATICS: quadratic equations
maths = {"lesson": {"id": "lesson-math-quadratic", "version": 1, "subject": "MATHEMATICS", "conceptCode": "MATH.ALG.QUADRATIC",
  "title": "Quadratic Equations",
  "body": {
   "objectives": ["Solve quadratic equations by factorisation and by the quadratic formula.", "Use the discriminant to decide the nature of the roots (real coefficients).",
                  "Use sum and product of roots without solving.", "Connect roots, vertex and sign of a quadratic to its graph."],
   "prerequisites": [{"conceptCode": "MATH.BRIDGE.POLY10", "title": "Class 10 bridge: polynomials, zeros and factorisation"}],
   "sections": [
    {"id": "idea", "title": "The big idea", "modes": ALL_MODES, "blocks": [
      p("A quadratic equation has the form ax² + bx + c = 0 with a ≠ 0. Its roots are the x-values where the graph y = ax² + bx + c meets the x-axis."),
      p("One number, the discriminant D = b² − 4ac, tells you how many times the parabola meets the x-axis, before you solve anything."),
      analogy("Think of D as a 'crossing detector': positive means the curve crosses the axis twice, zero means it just touches, negative means it misses. This is a picture for real-coefficient quadratics only.")]},
    {"id": "defs", "title": "Definitions", "modes": STD, "blocks": [
      defn("Quadratic equation", "ax² + bx + c = 0 where a, b, c are constants and a ≠ 0."),
      defn("Root", "A value of x that makes the equation true."), defn("Discriminant", "D = b² − 4ac.")]},
    {"id": "equations", "title": "Key results", "modes": ALL_MODES, "blocks": [
      eq("x = \\dfrac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}", "x = (−b ± √(b² − 4ac)) / (2a)", [("a, b, c", "coefficients (a ≠ 0)", "none")], ["Valid for any quadratic with a ≠ 0."]),
      eq("\\alpha + \\beta = -\\dfrac{b}{a},\\qquad \\alpha\\beta = \\dfrac{c}{a}", "α + β = −b/a ;  αβ = c/a", [("α, β", "the two roots (counted with multiplicity)", "none")]),
      lst(["Real coefficients, D > 0: two distinct real roots.", "D = 0: two equal real roots, x = −b/(2a).", "D < 0: no real roots; the roots are a pair of complex conjugates."]),
      p("A quadratic with roots α and β can be written x² − (α + β)x + αβ = 0 (taking a = 1).")]},
    {"id": "figures", "title": "Graphs", "modes": ALL_MODES, "blocks": [fig("fig-math-disc"), fig("fig-math-vertex")]},
    {"id": "derivation", "title": "Deeper: completing the square", "modes": DEEP, "blocks": [
      deriv("Deriving the quadratic formula", ["Divide by a: x² + (b/a)x + c/a = 0.", "Add and subtract (b/2a)²: (x + b/2a)² = (b² − 4ac)/(4a²).",
        "Take square roots: x + b/2a = ±√(b² − 4ac)/(2a).", "So x = (−b ± √D)/(2a). The vertex of y = ax² + bx + c is at x = −b/(2a), and its minimum (a > 0) value is −D/(4a)."])]},
    {"id": "examples", "title": "Worked examples", "modes": STD, "blocks": [
      ex("Example 1: factorise", "Solve x² − 5x + 6 = 0.", ["Find two numbers with product 6 and sum −5: −2 and −3.", "x² − 5x + 6 = (x − 2)(x − 3) = 0.", "So x = 2 or x = 3."], "x = 2 or x = 3"),
      ex("Example 2: symmetric function of roots", "If α and β are the roots of x² − 3x + 1 = 0, find α² + β².",
         ["α + β = 3 and αβ = 1.", "α² + β² = (α + β)² − 2αβ = 9 − 2 = 7."], "7"),
      ex("Example 3: equal roots", "Find k so that x² + kx + 9 = 0 has equal roots.", ["Equal roots need D = 0: k² − 4 × 1 × 9 = 0.", "k² = 36, so k = 6 or k = −6."], "k = ±6")]},
    {"id": "mistakes", "title": "Common mistakes", "modes": ALL_MODES, "blocks": [
      mistake("Writing sum of roots = b/a.", "The sum is −b/a; the product is c/a."), mistake("Dividing both sides by x and losing the root x = 0.", "Factorise instead: x(x − k) = 0 gives x = 0 or x = k."),
      mistake("Concluding 'no solution' when D < 0.", "There are no real roots, but there are two complex conjugate roots.")]},
    {"id": "misconception", "title": "Misconception check", "modes": STD, "blocks": [
      check("If a > 0 and D < 0, can ax² + bx + c ever be negative for real x?", "No. The parabola opens upward and never meets the x-axis, so it is positive for every real x.")]},
    {"id": "recap", "title": "Recap", "modes": ALL_MODES, "blocks": [lst([
      "x = (−b ± √D)/(2a), D = b² − 4ac.", "Sum −b/a, product c/a.", "Vertex at x = −b/(2a); minimum value −D/(4a) when a > 0."])]}],
   "recallCheck": {"prompt": "Without looking back: what is the sum of the roots of 2x² − 8x + 3 = 0?",
     "options": [{"id": "A", "text": "−4"}, {"id": "B", "text": "4"}, {"id": "C", "text": "3/2"}, {"id": "D", "text": "8"}],
     "correct": "B", "explanation": "Sum = −b/a = −(−8)/2 = 4."},
   "flashcards": [{"front": "Discriminant", "back": "D = b² − 4ac"}, {"front": "Sum and product of roots", "back": "−b/a and c/a"},
                  {"front": "Equal roots", "back": "D = 0, root −b/(2a)"}, {"front": "Vertex x-coordinate", "back": "−b/(2a)"}]}},
 "questions": [
  numeric("q-math-01", "Find the sum of the roots of 2x² − 7x + 3 = 0.", 3.5, 0.001, ["Sum = −b/a."], "−(−7)/2 = 3.5. (The roots are 3 and 1/2.)", 1, 40),
  numeric("q-math-02", "Find the product of the roots of 2x² − 7x + 3 = 0.", 1.5, 0.001, ["Product = c/a."], "3/2 = 1.5.", 1, 40),
  single("q-math-03", "The roots of x² + x + 1 = 0 are:",
     [("A", "real and distinct", "D = 1 − 4 = −3 < 0."), ("B", "real and equal", "That needs D = 0."), ("C", "non-real complex conjugates"), ("D", "rational", "D is negative, so the roots are not real.")],
     "C", ["Compute D = b² − 4ac."], "D = 1 − 4 = −3 < 0 with real coefficients, so the roots are a pair of non-real complex conjugates.", 1, 40),
  multi("q-math-04", "Which of the following equations have real and equal roots? Select all that apply.",
     [("A", "x² − 4x + 4 = 0"), ("B", "x² + 2x + 1 = 0"), ("C", "x² − 2x − 1 = 0", "D = 4 + 4 = 8 > 0, so the roots are distinct."), ("D", "4x² + 4x + 1 = 0")],
     ["A", "B", "D"], ["Equal roots need D = 0.", "Check each D carefully, including D."],
     "A: 16 − 16 = 0. B: 4 − 4 = 0. C: 4 + 4 = 8. D: 16 − 16 = 0. So A, B and D have equal roots.", 2, 75),
  numeric("q-math-05", "If α and β are the roots of x² − 4x + 1 = 0, find α² + β².", 14, 0.001,
     ["Use α² + β² = (α + β)² − 2αβ.", "α + β = 4, αβ = 1."], "α² + β² = 16 − 2 = 14.", 2, 60),
  single("q-math-06", "Which quadratic equation has roots 2 and −5?",
     [("A", "x² − 3x − 10 = 0", "This has roots 5 and −2 (sum 3)."), ("B", "x² + 3x − 10 = 0"), ("C", "x² + 3x + 10 = 0", "The product must be −10, not 10."), ("D", "x² − 7x + 10 = 0", "This has roots 2 and 5.")],
     "B", ["Use x² − (sum)x + product = 0.", "Sum = −3, product = −10."], "Sum = 2 + (−5) = −3; product = −10. So x² − (−3)x + (−10) = x² + 3x − 10 = 0.", 2, 50),
  numeric("q-math-07", "Find the positive value of k for which x² − kx + 16 = 0 has equal roots.", 8, 0.001,
     ["Set D = 0."], "D = k² − 64 = 0 gives k = ±8; the positive value is 8.", 2, 45),
  single("q-math-08", "The minimum value of x² − 6x + 10 for real x is:",
     [("A", "10", "That is the value at x = 0, not the minimum."), ("B", "1"), ("C", "3", "x = 3 is where the minimum occurs; the value there is 1."), ("D", "−1", "(x − 3)² + 1 is never less than 1.")],
     "B", ["Complete the square.", "The minimum occurs at x = −b/(2a)."], "x² − 6x + 10 = (x − 3)² + 1 ≥ 1, with equality at x = 3. The minimum value is 1.", 2, 50),
  numeric("q-math-09", "Find the larger root of x² − x − 12 = 0.", 4, 0.001, ["Look for two numbers with product −12 and sum −1."], "x² − x − 12 = (x − 4)(x + 3), so the roots are 4 and −3. The larger is 4.", 1, 45),
  single("q-math-10", "If a > 0 and b² − 4ac < 0, then for every real x the expression ax² + bx + c is:",
     [("A", "positive"), ("B", "negative", "An upward parabola that never touches the x-axis lies above it."), ("C", "zero for exactly one x", "That needs D = 0."), ("D", "sometimes positive and sometimes negative", "Changing sign would require crossing the x-axis, i.e. real roots.")],
     "A", ["Sketch the parabola: which way does it open?", "D < 0 means it never meets the x-axis."], "With a > 0 the parabola opens upward, and with D < 0 it never meets the x-axis, so the expression is always positive.", 3, 60, "ANALYSE")]}

PACKAGES = {"physics-projectile.json": physics, "chemistry-mole.json": chemistry, "biology-cell.json": biology, "mathematics-quadratic.json": maths}

TESTS = [{"id": "demo-mixed-short-01", "title": "Mixed short test (demo)", "demo": True, "durationSec": 720, "examProfileId": None, "solutionRelease": "AFTER_SUBMIT",
  "label": "Practice marking scheme. NOT an official NEET/JEE simulation; content is demo, academic review pending.",
  "scheme": {"id": "demo-practice-scheme-v1", "label": "Practice scheme: single +4/−1; multi +4, partial +1 per correct option if no wrong option, −2 if any wrong; numeric +4/0",
     "rules": {"SINGLE": {"correct": "4", "wrong": "-1", "unanswered": "0"},
               "MULTI": {"correct": "4", "wrong": "-2", "unanswered": "0", "partialPolicy": "PER_CORRECT_OPTION_IF_NO_WRONG", "partialPerOption": "1"},
               "NUMERIC": {"correct": "4", "wrong": "0", "unanswered": "0"}}},
  "questionIds": ["q-phy-02", "q-phy-07", "q-chem-04", "q-chem-06", "q-bio-02", "q-bio-08", "q-math-03", "q-math-05"]}]

FIGURE_META = {
 "fig-phy-traj": "Projectile trajectory (u = 20 m/s, θ = 45°)", "fig-phy-comp": "Velocity components along the path",
 "fig-chem-molemap": "Mole conversion map", "fig-chem-limiting": "Limiting reagent: particle picture",
 "fig-bio-animal": "Generalised animal cell (schematic)", "fig-bio-prokaryote": "Generalised bacterial cell (schematic)",
 "fig-math-disc": "Discriminant and number of real roots", "fig-math-vertex": "Roots, vertex and axis of y = x² − 5x + 6"}
UNITS = {"fig-phy-traj": "Axes in metres; equal scales on both axes (12 px per m).", "fig-phy-comp": "Velocity arrows drawn at 3 px per m/s; positions at 12 px per m.",
         "fig-chem-molemap": "M in g/mol; Nₐ in mol⁻¹; Vₘ in L/mol at stated conditions.", "fig-chem-limiting": "Each drawn molecule represents 0.5 mol.",
         "fig-bio-animal": "Not to scale.", "fig-bio-prokaryote": "Not to scale.", "fig-math-disc": "Unitless axes; 1 grid unit = 1.", "fig-math-vertex": "Unitless axes; 1 grid unit = 1."}

def main():
    write("sources.json", SOURCES); write("exam_profiles.json", PROFILES); write("concepts.json", CONCEPTS)
    write("syllabus/jee_advanced_2026.json", jee_adv_syllabus())
    write("syllabus/neet_ug_2026_partial.json", partial_unverified("NEET_UG-2026", "NU26", [
        ("PHYSICS", "Kinematics", "PHY.KIN.PROJECTILE"), ("CHEMISTRY", "Some Basic Concepts in Chemistry", "CHEM.MOLE.STOICH"),
        ("BIOLOGY", "Cell Structure and Function", "BIO.CELL.STRUCTURE")], "SRC-NEET-2026-NMC"))
    write("syllabus/jee_main_2026_partial.json", partial_unverified("JEE_MAIN_P1-2026", "JM26", [
        ("PHYSICS", "Kinematics", "PHY.KIN.PROJECTILE"), ("CHEMISTRY", "Some Basic Concepts in Chemistry", "CHEM.MOLE.STOICH"),
        ("MATHEMATICS", "Complex Numbers and Quadratic Equations", "MATH.ALG.QUADRATIC")], "SRC-JEEMAIN-2026-IB"))
    meta = []
    for fn in figures.ALL:
        fid, s = fn()
        import xml.dom.minidom; xml.dom.minidom.parseString(s)  # fail the build on invalid XML
        write(f"figures/{fid}.svg", s)
        desc = s.split("<desc id='%s-d'>" % fid)[1].split("</desc>")[0]
        meta.append({"id": fid, "file": f"{fid}.svg", "title": FIGURE_META[fid], "altText": desc, "caption": FIGURE_META[fid] + ". Demo figure; academic review pending.",
                     "unitsNote": UNITS[fid], "attribution": "Original figure generated by content/tools/figures.py (NEETIITPro demo)",
                     "license": "Original; intended CC BY-NC-SA 4.0 (pending legal confirmation)", "generator": f"content/tools/figures.py::{fn.__name__}"})
    write("figures/figures.json", meta)
    for name, pkg in PACKAGES.items():
        assert len(pkg["questions"]) == 10, name
        ex_count = sum(1 for s in pkg["lesson"]["body"]["sections"] for b in s["blocks"] if b["type"] == "example")
        fig_count = sum(1 for s in pkg["lesson"]["body"]["sections"] for b in s["blocks"] if b["type"] == "figure")
        assert ex_count >= 3 and fig_count >= 2, (name, ex_count, fig_count)
        write(f"packages/{name}", pkg)
    write("tests.json", TESTS)
    print("seed written to", ROOT)

if __name__ == "__main__":
    main()
