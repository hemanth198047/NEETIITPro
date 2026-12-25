#!/usr/bin/env python3
"""Builds the seed syllabus trees and the chapter-notes lessons from the hand-written sources in content/authoring.

  python3 scripts/gen-content.py          write content/seed/syllabus/*.json, content/seed/packages/notes-*.json, concepts
  python3 scripts/gen-content.py --check  fail if any generated file is out of date (SyllabusSeedTest runs this check too)

content/authoring/notes-*.txt  one block per chapter:
  === CODE | Title | class | SUBJECT [| vN]   (bump vN when a note changes: published versions are never edited)
  topics: a; b; c              syllabus topics (paraphrased, not copied from the official PDF)
  idea: paragraph              (repeatable)
  key: point                   (repeatable)
  def: term :: meaning         (repeatable; also become flashcards)
  eq: latex :: plain text      (repeatable)
  mistake: mistake :: fix      (repeatable)
  check: question :: answer
  mcq: prompt :: A | B | C | D :: correct letter :: explanation
  tip: exam tip
content/authoring/exams.txt  the three syllabus trees; see the comments in that file.
"""
import json, re, sys, pathlib
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import content_learning

ROOT = pathlib.Path(__file__).resolve().parent.parent
AUTH = ROOT / "content" / "authoring"
SEED = ROOT / "content" / "seed"
AUTHOR_NOTE = ("Draft chapter notes written with AI help (Claude) for NEETIITPro. Not yet reviewed by a subject teacher; "
               "check against NCERT and the official syllabus before relying on them.")


def fail(msg):
    sys.exit("gen-content: " + msg)


def parse_notes():
    notes, cur = {}, None
    for f in sorted(AUTH.glob("notes-*.txt")):
        for ln, raw in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            where = f"{f.name}:{ln}"
            if line.startswith("=== "):
                parts = [p.strip() for p in line[4:].split("|")]
                if len(parts) not in (4, 5):
                    fail(f"{where}: header needs CODE | Title | class | SUBJECT [| vN]")
                code, title, cls, subj = parts[:4]
                ver = int(parts[4][1:]) if len(parts) == 5 else 1  # bump (| v2) whenever a published note changes
                if code in notes:
                    fail(f"{where}: duplicate {code}")
                if not re.fullmatch(r"[A-Z]+(\.[A-Z0-9_]+)+", code):
                    fail(f"{where}: bad code {code}")
                cur = notes[code] = {"version": ver, "code": code, "title": title, "cls": cls, "subject": subj, "topics": [], "idea": [], "key": [],
                                     "def": [], "eq": [], "mistake": [], "check": [], "mcq": None, "tip": [], "where": where}
                continue
            if cur is None or ":" not in line:
                fail(f"{where}: expected 'field: value'")
            field, val = line.split(":", 1)
            field, val = field.strip(), val.strip()
            if field == "topics":
                cur["topics"] += [t.strip() for t in val.split(";") if t.strip()]
            elif field in ("idea", "key", "tip"):
                cur[field].append(val)
            elif field in ("def", "eq", "mistake", "check"):
                parts = [p.strip() for p in val.split(" :: ")]
                if len(parts) != 2:
                    fail(f"{where}: {field} needs 'a :: b'")
                cur[field].append(parts)
            elif field == "mcq":
                parts = [p.strip() for p in val.split(" :: ")]
                if len(parts) != 4:
                    fail(f"{where}: mcq needs prompt :: A | B | C | D :: letter :: explanation")
                opts = [o.strip() for o in parts[1].split(" | ")]
                if len(opts) != 4 or parts[2] not in "ABCD" or len(parts[2]) != 1:
                    fail(f"{where}: mcq needs four options and a letter A-D")
                cur["mcq"] = (parts[0], opts, parts[2], parts[3])
            else:
                fail(f"{where}: unknown field {field}")
    for n in notes.values():
        for need in ("topics", "idea", "key", "mistake"):
            if not n[need]:
                fail(f"{n['where']}: {n['code']} has no {need}")
        if not n["mcq"]:
            fail(f"{n['where']}: {n['code']} has no mcq")
    return notes


def slug(code):
    parts = code.lower().split(".")  # PHY.U.MEASURE -> phy-measure ; BIO.C.CELL_CYCLE -> bio-cell-cycle
    return "-".join([parts[0], *parts[2:]]).replace("_", "-")


def lesson(n):
    secs = [{"id": "idea", "title": "The big idea", "modes": ["quick", "standard", "deep"], "blocks": [{"type": "p", "text": t} for t in n["idea"]]},
            {"id": "syllabus", "title": "What the syllabus covers", "modes": ["standard", "deep"], "blocks": [{"type": "list", "items": n["topics"]}]},
            {"id": "keys", "title": "Key points", "modes": ["quick", "standard", "deep"], "blocks": [{"type": "list", "items": n["key"]}]}]
    if n["def"]:
        secs.append({"id": "defs", "title": "Definitions", "modes": ["standard", "deep"],
                     "blocks": [{"type": "definition", "term": a, "text": b} for a, b in n["def"]]})
    if n["eq"]:
        secs.append({"id": "equations", "title": "Key formulas", "modes": ["quick", "standard", "deep"],
                     "blocks": [{"type": "equation", "latex": a, "plain": b} for a, b in n["eq"]]})
    secs.append({"id": "mistakes", "title": "Common mistakes", "modes": ["quick", "standard", "deep"],
                 "blocks": [{"type": "mistake", "mistake": a, "fix": b} for a, b in n["mistake"]]})
    if n["check"]:
        secs.append({"id": "check", "title": "Check yourself", "modes": ["standard", "deep"],
                     "blocks": [{"type": "check", "prompt": a, "answer": b} for a, b in n["check"]]})
    if n["tip"]:
        secs.append({"id": "tip", "title": "Exam tip", "modes": ["quick", "standard", "deep"], "blocks": [{"type": "p", "text": t} for t in n["tip"]]})
    p, opts, correct, why = n["mcq"]
    body = {"prerequisites": [],
            "notesStatus": "AI_DRAFT",
            "authorNote": AUTHOR_NOTE,
            "sections": secs,
            "recallCheck": {"prompt": p, "options": [{"id": "ABCD"[i], "text": o} for i, o in enumerate(opts)], "correct": correct, "explanation": why},
            "flashcards": [{"front": a, "back": b} for a, b in n["def"][:8]]}
    return {"lesson": {"id": "notes-" + slug(n["code"]), "version": n["version"], "subject": n["subject"], "conceptCode": n["code"],
                       "title": n["title"], "provenance": "AI_DRAFT", "body": body}, "questions": []}


SUBJ_SHORT = {"PHYSICS": "PHY", "CHEMISTRY": "CHE", "MATHEMATICS": "MAT", "BIOLOGY": "BIO"}
SUBJ_TITLE = {"PHYSICS": "Physics", "CHEMISTRY": "Chemistry", "MATHEMATICS": "Mathematics", "BIOLOGY": "Biology"}


def parse_exams(notes):
    """exams.txt:
         @profile PROFILE_ID | prefix | sourceId | output file | depth note
         # SUBJECT
         U Title = CODE [; topics: a; b]       unit that is one chapter (topics from the notes unless given)
         U Title                               unit with chapters below it
           C [Title] = CODE [; topics: a; b]   chapter (title from the notes when left out)
    """
    exams, cur, subj = [], None, None
    for ln, raw in enumerate((AUTH / "exams.txt").read_text(encoding="utf-8").splitlines(), 1):
        if not raw.strip() or raw.strip().startswith("//"):
            continue
        where = f"exams.txt:{ln}"
        line = raw.strip()
        if line.startswith("@profile "):
            pid, prefix, src, out, depth = [p.strip() for p in line[9:].split("|")]
            cur = {"profileId": pid, "prefix": prefix, "source": src, "out": out, "depth": depth, "subjects": []}
            exams.append(cur)
        elif line.startswith("# "):
            subj = {"subject": line[2:].strip(), "units": []}
            cur["subjects"].append(subj)
        elif line.startswith("U ") or line.startswith("C "):
            kind, rest = line[0], line[2:]
            topics = None
            if "; topics:" in rest:
                rest, t = rest.split("; topics:", 1)
                topics = [x.strip() for x in t.split(";") if x.strip()]
            title, code = (rest.split("=", 1) + [None])[:2] if "=" in rest else (rest, None)
            title, code = title.strip(), code.strip() if code else None
            extra = []
            if code and "+" in code:  # existing hand-made concepts (with their own demo lessons) mapped to the same node
                code, *extra = [x.strip() for x in code.split("+")]
            if code and code not in notes:
                fail(f"{where}: no notes for {code}")
            node = {"title": title or (notes[code]["title"] if code else ""), "code": code, "topics": topics, "extra": extra, "chapters": [], "where": where}
            if not node["title"]:
                fail(f"{where}: needs a title")
            if kind == "U":
                subj["units"].append(node)
            else:
                if not subj["units"] or subj["units"][-1]["code"]:
                    fail(f"{where}: chapter outside a unit with chapters")
                subj["units"][-1]["chapters"].append(node)
        else:
            fail(f"{where}: cannot read line")
    return exams


def tree(e, notes):
    nodes, used = [], set()
    P = e["prefix"]

    def add(i, parent, level, subject, title, ordinal, code=None, extra=()):
        n = {"id": i, "parentId": parent, "level": level, "subject": subject, "title": title, "ordinal": ordinal,
             "verification": "EXTRACTED_PENDING_REVIEW", "sourceId": e["source"]}
        if code:
            n["concepts"] = [code, *extra]
            used.add(code)
        nodes.append(n)

    def topics(parent, node, subject):
        ts = node["topics"] if node["topics"] is not None else notes[node["code"]]["topics"]
        for k, t in enumerate(ts, 1):
            add(f"{parent}-T{k:02d}", parent, "TOPIC", subject, t, k)

    for s in e["subjects"]:
        sub = s["subject"]
        sid = f"{P}-{sub}"
        add(sid, None, "SUBJECT", sub, SUBJ_TITLE[sub], 0)
        for ui, u in enumerate(s["units"], 1):
            uid = f"{P}-{SUBJ_SHORT[sub]}-U{ui:02d}"
            add(uid, sid, "UNIT", sub, f"Unit {ui}: {u['title']}", ui, u["code"], u["extra"])
            if u["code"]:
                if u["chapters"]:
                    fail(f"{u['where']}: a unit with a code cannot have chapters")
                topics(uid, u, sub)
            else:
                if not u["chapters"]:
                    fail(f"{u['where']}: unit has neither a code nor chapters")
                for ci, ch in enumerate(u["chapters"], 1):
                    cid = f"{uid}-C{ci:02d}"
                    add(cid, uid, "CHAPTER", sub, ch["title"], ci, ch["code"], ch["extra"])
                    topics(cid, ch, sub)
    return {"profileId": e["profileId"], "depth": e["depth"], "nodes": nodes}, used


def outputs():
    notes = parse_notes()
    exams = parse_exams(notes)
    out, used = {}, set()
    for e in exams:
        t, u = tree(e, notes)
        used |= u
        out[SEED / "syllabus" / e["out"]] = t
    unused = sorted(set(notes) - used)
    if unused:
        fail("notes not used by any syllabus: " + ", ".join(unused))
    seen = {}
    for n in notes.values():
        if slug(n["code"]) in seen:
            fail(f"{n['code']} and {seen[slug(n['code'])]} would share the lesson id notes-{slug(n['code'])}")
        seen[slug(n["code"])] = n["code"]
        out[SEED / "packages" / f"notes-{slug(n['code'])}.json"] = lesson(n)
    concepts = json.loads((SEED / "concepts.json").read_text(encoding="utf-8"))
    keep = [c for c in concepts["concepts"] if not c.get("generated")]
    declared = content_learning.declared_concepts(AUTH)
    known = {c["code"] for c in keep} | {d["code"] for d in declared}
    for e in exams:
        for s in e["subjects"]:
            for u in s["units"]:
                for x in [u, *u["chapters"]]:
                    for k in x["extra"]:
                        if k not in known:
                            fail(f"{x['where']}: {k} is not in concepts.json")
    keep += [{"code": n["code"], "subject": n["subject"], "title": n["title"], "generated": True} for n in notes.values()]
    keep += [{**d, "generated": True} for d in declared]
    try:
        packages, skills, miscs = content_learning.build(AUTH, {c["code"] for c in keep})
    except content_learning.AuthoringError as e:
        fail(str(e))
    for lid, pkg in packages.items():
        out[SEED / "packages" / f"{lid}.json"] = pkg
    out[SEED / "skills.json"] = skills
    out[SEED / "misconceptions.json"] = miscs
    out[SEED / "concepts.json"] = {**concepts, "concepts": keep}
    return out


def coverage(out):
    """docs/CONTENT_COVERAGE.csv: one row per syllabus node that maps to content, with what exists for it in the seed."""
    import csv, io
    generated = {f.name: obj for f, obj in out.items() if f.parent.name == "packages"}
    pkgs = [generated[n] for n in sorted(generated)]
    for f in sorted((SEED / "packages").glob("*.json")):
        if f.name not in generated and not f.name.startswith(("notes-", "learn-")):
            pkgs.append(json.loads(f.read_text(encoding="utf-8")))  # hand-made demo packages
    by = {}
    for p in pkgs:
        l = p["lesson"]
        blocks = [b for s in l["body"]["sections"] for b in s["blocks"]]
        by.setdefault(l["conceptCode"], []).append((l["id"], l.get("provenance", "DEMO"), sum(b["type"] == "example" for b in blocks),
                                                    sum(b["type"] == "figure" for b in blocks), len(p["questions"])))
    buf = io.StringIO()
    w = csv.writer(buf, lineterminator="\n")
    w.writerow(["profile", "node_id", "subject", "level", "title", "syllabus_verification", "language", "lesson_ids", "worked_examples",
                "figures", "questions", "content_status", "human_reviewed_items", "other_languages"])
    for f in sorted(out):
        if f.parent.name != "syllabus":
            continue
        t = out[f]
        for n in t["nodes"]:
            if "concepts" not in n:
                continue
            rows = [r for k in n["concepts"] for r in by.get(k, [])]
            status = "NO_CONTENT" if not rows else "+".join(sorted({"AI_DRAFT_REVIEW_PENDING" if r[1] == "AI_DRAFT" else "DEMO_REVIEW_PENDING" for r in rows}))
            w.writerow([t["profileId"], n["id"], n["subject"], n["level"], n["title"], n["verification"], "en", ";".join(r[0] for r in rows),
                        sum(r[2] for r in rows), sum(r[3] for r in rows), sum(r[4] for r in rows), status, 0, "hi/te: not started"])
    return buf.getvalue()


def dump(obj):
    return json.dumps(obj, ensure_ascii=False, indent=1) + "\n"


def main():
    check = "--check" in sys.argv
    out = outputs()
    stale = []
    expected = {p.name for p in out if p.parent.name == "packages"}
    for p in list((SEED / "packages").glob("notes-*.json")) + list((SEED / "packages").glob("learn-*.json")):
        if p.name not in expected:
            stale.append(str(p.relative_to(ROOT)) + " (no longer generated)")
            if not check:
                p.unlink()
    texts = {p: dump(obj) for p, obj in out.items()}
    texts[ROOT / "docs" / "CONTENT_COVERAGE.csv"] = coverage(out)
    for p, text in texts.items():
        if not p.exists() or p.read_text(encoding="utf-8") != text:
            stale.append(str(p.relative_to(ROOT)))
            if not check:
                p.write_text(text, encoding="utf-8")
    if check:
        if stale:
            fail("out of date, run python3 scripts/gen-content.py: " + ", ".join(stale[:10]))
        print("gen-content: up to date")
    else:
        names = [p.name for p in out if p.parent.name == "packages"]
        qs = sum(len(out[p]["questions"]) for p in out if p.parent.name == "packages")
        print(f"gen-content: {sum(n.startswith('notes-') for n in names)} chapter notes, {sum(n.startswith('learn-') for n in names)} concept builders, "
              f"{qs} checked questions, {len([p for p in out if p.parent.name == 'syllabus'])} syllabi, {len(stale)} files written")


if __name__ == "__main__":
    main()
