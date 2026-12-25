"""Concept-builder lessons, question banks and the skill/misconception catalogue (used by scripts/gen-content.py).

content/authoring/catalogue-*.txt
  @skill CODE | concept | title | lesson-id#section
  @misc  CODE | concept | skill-or-dash | what the student believes | the correct idea | lesson-id#section

content/authoring/learn-*.txt  (one concept-builder lesson per file; a file may also hold its question bank)
  === LEARN lesson-id | CONCEPT | Title | SUBJECT [| vN]
  ## section-id | Section title | quick,standard,deep
  p: text                         analogy: text                 def: term :: meaning
  eq: latex :: plain              list: a ;; b ;; c             mistake: mistake :: fix
  check: question :: answer       derive: title :: step || step
  example: title :: problem :: step || step || step :: answer
  sim: projectile :: text alternative for people who cannot use the simulation
  card: front :: back             (flashcards)

  === BANK CONCEPT | lesson-id      questions below belong to CONCEPT and are stored with the lesson
  --- Q question-id | SINGLE|MULTI|NUMERIC | d1-5 | seconds | REMEMBER|UNDERSTAND|APPLY|ANALYSE | skills: A, B [| diag] [| vN]
  stem: text
  A: option text [:: why it is wrong [:: MISCONCEPTION.CODE]]   (prefix the letter with * for a correct option: *B: ...)
  answer: value [± tolerance]      (NUMERIC)
  hint: text                       (repeatable)
  solution: text
  calc: expression = value         (repeatable; recomputed here, must agree within 1%: degrees with sind(), cosd(), tand())
"""
import ast, json, math, re


class AuthoringError(Exception):
    pass


SAFE = {"sqrt": math.sqrt, "sin": math.sin, "cos": math.cos, "tan": math.tan, "asin": math.asin, "acos": math.acos, "atan": math.atan,
        "sind": lambda d: math.sin(math.radians(d)), "cosd": lambda d: math.cos(math.radians(d)), "tand": lambda d: math.tan(math.radians(d)),
        "asind": lambda x: math.degrees(math.asin(x)), "acosd": lambda x: math.degrees(math.acos(x)), "atand": lambda x: math.degrees(math.atan(x)),
        "log": math.log10, "ln": math.log, "exp": math.exp, "pi": math.pi, "e": math.e, "abs": abs, "hypot": math.hypot}


def calc(expr, where):
    tree = ast.parse(expr, mode="eval")
    for n in ast.walk(tree):
        if isinstance(n, ast.Name) and n.id not in SAFE:
            raise AuthoringError(f"{where}: unknown name '{n.id}' in calc")
        if not isinstance(n, (ast.Expression, ast.BinOp, ast.UnaryOp, ast.Call, ast.Name, ast.Load, ast.Constant, ast.operator, ast.unaryop)):
            raise AuthoringError(f"{where}: calc may use numbers, + - * / ** and the listed functions only")
    return eval(compile(tree, where, "eval"), {"__builtins__": {}}, dict(SAFE))


def num(text):
    """The first number in an option or answer text ('12.5 m/s' -> 12.5; '2 × 10⁻³' -> 0.002)."""
    t = text.replace("−", "-").replace(",", "").strip()
    if not re.match(r"-?\d", t):
        return None  # symbolic answers such as F/4 or "twice the Earth's" are not compared with calc
    t = sci(t)
    f = re.match(r"\s*(-?\d+(?:\.\d+)?)\s*/\s*(\d+(?:\.\d+)?)", t)  # a leading fraction such as 2/7
    if f:
        return float(f.group(1)) / float(f.group(2))
    m = re.search(r"-?\d+(\.\d+)?(e-?\d+)?", t)
    return float(m.group(0)) if m else None


def sci(t):
    """'1.76 × 10¹⁴' -> '1.76e14' so that powers of ten count as part of the number."""
    return re.sub(r"\s*×\s*10\^?([⁻\-]?[0-9⁰¹²³⁴⁵⁶⁷⁸⁹]+)", lambda m: "e" + m.group(1).translate(str.maketrans("⁻⁰¹²³⁴⁵⁶⁷⁸⁹", "-0123456789")), t)


def nums(text):
    t = sci(text.replace("−", "-").replace(",", ""))
    return [float(m.group(0)) for m in re.finditer(r"-?\d+(\.\d+)?(e-?\d+)?", t)]


def words(text):
    return re.sub(r"[-−]?\d+(\.\d+)?|[^a-z]+", " ", text.lower()).split()


def close(a, b):
    return abs(a - b) <= max(1e-9, 0.01 * max(abs(a), abs(b)))


def parse(files):
    lessons, banks, skills, miscs = {}, [], {}, {}
    for f in files:
        cur = sec = bank = q = None
        lines = f.read_text(encoding="utf-8").splitlines()
        for ln, raw in enumerate(lines, 1):
            line = raw.strip()
            where = f"{f.name}:{ln}"
            if not line or line.startswith("#") and not line.startswith("##"):
                continue
            if line.startswith("@concept "):
                continue  # read by gen-content.py (declared_concepts)
            if line.startswith("@skill "):
                p = [x.strip() for x in line[7:].split("|")]
                if len(p) != 4:
                    raise AuthoringError(f"{where}: @skill CODE | concept | title | lesson#section")
                lesson, _, section = p[3].partition("#")
                if p[0] in skills:
                    raise AuthoringError(f"{where}: duplicate skill {p[0]}")
                skills[p[0]] = {"code": p[0], "concept": p[1], "title": p[2], "lesson": lesson or None, "section": section or None, "ordinal": len(skills), "where": where}
                continue
            if line.startswith("@misc "):
                p = [x.strip() for x in line[6:].split("|")]
                if len(p) != 6:
                    raise AuthoringError(f"{where}: @misc CODE | concept | skill | belief | fix | lesson#section")
                lesson, _, section = p[5].partition("#")
                if p[0] in miscs:
                    raise AuthoringError(f"{where}: duplicate misconception {p[0]}")
                miscs[p[0]] = {"code": p[0], "concept": p[1], "skill": None if p[2] == "-" else p[2], "title": p[3], "fix": p[4],
                               "lesson": lesson or None, "section": section or None, "where": where}
                continue
            if line.startswith("=== LEARN "):
                p = [x.strip() for x in line[10:].split("|")]
                if len(p) not in (4, 5):
                    raise AuthoringError(f"{where}: === LEARN lesson-id | CONCEPT | Title | SUBJECT [| vN]")
                if p[0] in lessons:
                    raise AuthoringError(f"{where}: duplicate lesson {p[0]}")
                cur = lessons[p[0]] = {"id": p[0], "concept": p[1], "title": p[2], "subject": p[3], "version": int(p[4][1:]) if len(p) == 5 else 1,
                                       "sections": [], "cards": [], "where": where}
                sec = bank = q = None
                continue
            if line.startswith("=== BANK "):
                p = [x.strip() for x in line[9:].split("|")]
                bank = {"concept": p[0], "lesson": p[1], "questions": [], "where": where}
                banks.append(bank)
                q = None
                continue
            if line.startswith("## "):
                if cur is None or bank is not None:
                    raise AuthoringError(f"{where}: section outside a LEARN block")
                p = [x.strip() for x in line[3:].split("|")]
                if len(p) != 3:
                    raise AuthoringError(f"{where}: ## id | title | modes")
                sec = {"id": p[0], "title": p[1], "modes": [m.strip() for m in p[2].split(",")], "blocks": []}
                cur["sections"].append(sec)
                continue
            if line.startswith("--- Q "):
                if bank is None:
                    raise AuthoringError(f"{where}: question outside a BANK block")
                p = [x.strip() for x in line[6:].split("|")]
                if len(p) < 6:
                    raise AuthoringError(f"{where}: --- Q id | type | dN | seconds | level | skills: ...")
                flags = p[6:]
                ver = 1
                for fl in flags:
                    if re.fullmatch(r"v\d+", fl):
                        ver = int(fl[1:])
                if not p[5].startswith("skills:"):
                    raise AuthoringError(f"{where}: sixth field must be 'skills: A, B'")
                q = {"id": p[0], "qtype": p[1], "difficulty": int(p[2][1:]), "expectedTimeSec": int(p[3].rstrip("s")), "cognitiveLevel": p[4],
                     "skills": [s.strip() for s in p[5][7:].split(",") if s.strip()], "diagnostic": "diag" in flags, "version": ver,
                     "options": [], "hints": [], "calcs": [], "answer": None, "stem": None, "solution": None, "where": where}
                bank["questions"].append(q)
                continue
            if ":" not in line:
                raise AuthoringError(f"{where}: expected 'field: value'")
            field, val = line.split(":", 1)
            field, val = field.strip(), val.strip()
            if q is not None:
                m = re.fullmatch(r"(\*?)([A-F])", field)
                if m:
                    parts = [x.strip() for x in val.split(" :: ")]
                    o = {"id": m.group(2), "text": parts[0]}
                    if len(parts) > 1 and parts[1]:
                        o["whyWrong"] = parts[1]
                    if len(parts) > 2 and parts[2]:
                        o["misconception"] = parts[2]
                    o["_correct"] = bool(m.group(1))
                    q["options"].append(o)
                elif field == "stem":
                    q["stem"] = val
                elif field == "hint":
                    q["hints"].append(val)
                elif field == "solution":
                    q["solution"] = val
                elif field == "answer":
                    v, _, tol = val.partition("±")
                    q["answer"] = (v.strip(), tol.strip() or None)
                elif field == "calc":
                    e, _, v = val.rpartition("=")
                    q["calcs"].append((e.strip(), v.strip(), where))
                else:
                    raise AuthoringError(f"{where}: unknown question field {field}")
                continue
            if sec is None:
                raise AuthoringError(f"{where}: content before the first ## section")
            sp = lambda n: [x.strip() for x in val.split(" :: ")] if n else None
            if field == "p":
                sec["blocks"].append({"type": "p", "text": val})
            elif field == "analogy":
                sec["blocks"].append({"type": "analogy", "text": val})
            elif field == "def":
                a, b = need(sp(1), 2, where); sec["blocks"].append({"type": "definition", "term": a, "text": b})
            elif field == "eq":
                a, b = need(sp(1), 2, where); sec["blocks"].append({"type": "equation", "latex": a, "plain": b})
            elif field == "list":
                sec["blocks"].append({"type": "list", "items": [x.strip() for x in val.split(";;")]})
            elif field == "mistake":
                a, b = need(sp(1), 2, where); sec["blocks"].append({"type": "mistake", "mistake": a, "fix": b})
            elif field == "check":
                a, b = need(sp(1), 2, where); sec["blocks"].append({"type": "check", "prompt": a, "answer": b})
            elif field == "derive":
                a, b = need(sp(1), 2, where); sec["blocks"].append({"type": "derivation", "title": a, "steps": [x.strip() for x in b.split("||")]})
            elif field == "example":
                t, pr, st, an = need(sp(1), 4, where)
                sec["blocks"].append({"type": "example", "title": t, "problem": pr, "steps": [x.strip() for x in st.split("||")], "answer": an})
            elif field == "sim":
                k, alt = need(sp(1), 2, where); sec["blocks"].append({"type": "simulation", "kind": k, "textAlternative": alt})
            elif field == "card":
                a, b = need(sp(1), 2, where); cur["cards"].append({"front": a, "back": b})
            else:
                raise AuthoringError(f"{where}: unknown lesson field {field}")
    return lessons, banks, skills, miscs


def need(parts, n, where):
    if len(parts) != n:
        raise AuthoringError(f"{where}: needs {n} parts separated by ' :: '")
    return parts


def check_question(q, skills, miscs):
    w = q["where"]
    if not q["stem"] or not q["solution"]:
        raise AuthoringError(f"{w}: {q['id']} needs a stem and a solution")
    if not q["hints"]:
        raise AuthoringError(f"{w}: {q['id']} needs at least one hint")
    if not q["skills"]:
        raise AuthoringError(f"{w}: {q['id']} needs at least one skill")
    for s in q["skills"]:
        if s not in skills:
            raise AuthoringError(f"{w}: unknown skill {s}")
    if q["qtype"] in ("SINGLE", "MULTI"):
        if len(q["options"]) != 4 or [o["id"] for o in q["options"]] != ["A", "B", "C", "D"]:
            raise AuthoringError(f"{w}: {q['id']} needs options A, B, C, D in order")
        correct = [o["id"] for o in q["options"] if o["_correct"]]
        if q["qtype"] == "SINGLE" and len(correct) != 1:
            raise AuthoringError(f"{w}: {q['id']} SINGLE needs exactly one *correct option")
        if q["qtype"] == "MULTI" and len(correct) < 2:
            raise AuthoringError(f"{w}: {q['id']} MULTI needs two or more *correct options")
        for o in q["options"]:
            if not o["_correct"] and "whyWrong" not in o:
                raise AuthoringError(f"{w}: {q['id']} option {o['id']} needs ':: why it is wrong'")
            if o["_correct"] and ("whyWrong" in o or "misconception" in o):
                raise AuthoringError(f"{w}: {q['id']} correct option {o['id']} cannot carry a why-wrong or misconception")
            if "misconception" in o and o["misconception"] not in miscs:
                raise AuthoringError(f"{w}: unknown misconception {o['misconception']}")
        if len({o["text"] for o in q["options"]}) != 4:
            raise AuthoringError(f"{w}: {q['id']} has repeated option texts")
        key = {"correct": correct}
    elif q["qtype"] == "NUMERIC":
        if not q["answer"]:
            raise AuthoringError(f"{w}: {q['id']} NUMERIC needs 'answer: value ± tol'")
        v, tol = q["answer"]
        float(v)
        key = {"value": v, "absTol": tol or str(max(abs(float(v)) * 0.01, 0.001))}
    else:
        raise AuthoringError(f"{w}: unknown type {q['qtype']}")
    # numbers: every calc must agree with its stated value, and with the keyed answer where the answer is numeric
    for e, v, cw in q["calcs"]:
        got = calc(e, cw)
        if not close(got, float(v)):
            raise AuthoringError(f"{cw}: calc {e} = {got:.6g}, not {v}")
    if q["calcs"]:
        target = float(q["calcs"][-1][1])
        if q["qtype"] == "NUMERIC":
            if not close(float(q["answer"][0]), target):
                raise AuthoringError(f"{w}: {q['id']} answer {q['answer'][0]} disagrees with calc {target}")
        elif q["qtype"] == "SINGLE":
            right = next(o for o in q["options"] if o["_correct"])
            n = num(right["text"])
            if n is not None and not close(n, target):
                raise AuthoringError(f"{w}: {q['id']} correct option '{right['text']}' disagrees with calc {target}")
            for o in q["options"]:
                if not o["_correct"] and n is not None and nums(o["text"]) and len(nums(o["text"])) == len(nums(right["text"])) \
                        and all(close(a, b) for a, b in zip(nums(o["text"]), nums(right["text"]))) \
                        and words(o["text"]) == words(right["text"]):
                    raise AuthoringError(f"{w}: {q['id']} wrong option {o['id']} has the same value as the answer")
    elif q["qtype"] == "NUMERIC":
        raise AuthoringError(f"{w}: {q['id']} NUMERIC needs a calc line that recomputes the answer")
    out = {"id": q["id"], "version": q["version"], "qtype": q["qtype"], "stem": q["stem"]}
    if q["options"]:
        out["options"] = [{k: v for k, v in o.items() if not k.startswith("_")} for o in q["options"]]
    out.update({"answerKey": key, "hints": q["hints"], "solution": q["solution"], "difficulty": q["difficulty"],
                "expectedTimeSec": q["expectedTimeSec"], "cognitiveLevel": q["cognitiveLevel"], "skills": q["skills"],
                "diagnostic": q["diagnostic"], "provenance": "AI_DRAFT"})
    if not 1 <= q["difficulty"] <= 5:
        raise AuthoringError(f"{w}: difficulty 1-5")
    if q["cognitiveLevel"] not in ("REMEMBER", "UNDERSTAND", "APPLY", "ANALYSE"):
        raise AuthoringError(f"{w}: cognitive level REMEMBER, UNDERSTAND, APPLY or ANALYSE")
    return out


AUTHOR_NOTE = ("Concept-builder lesson written with AI help (Claude) for NEETIITPro. Not yet reviewed by a subject teacher; "
               "the numbers in its questions were recomputed by the build, but the explanations still need a teacher's check.")


def declared_concepts(auth_dir):
    """@concept CODE | SUBJECT | Title lines in catalogue files: concepts taught only by concept builders (e.g. maths for physics)."""
    out = []
    for f in sorted(auth_dir.glob("catalogue-*.txt")):
        for raw in f.read_text(encoding="utf-8").splitlines():
            if raw.strip().startswith("@concept "):
                p = [x.strip() for x in raw.strip()[9:].split("|")]
                if len(p) != 3:
                    raise AuthoringError(f"{f.name}: @concept CODE | SUBJECT | Title")
                out.append({"code": p[0], "subject": p[1], "title": p[2]})
    return out


def build(auth_dir, known_concepts):
    files = sorted(auth_dir.glob("catalogue-*.txt")) + sorted(auth_dir.glob("learn-*.txt"))
    lessons, banks, skills, miscs = parse(files)
    for s in skills.values():
        if s["concept"] not in known_concepts:
            raise AuthoringError(f"{s['where']}: unknown concept {s['concept']}")
        if s["lesson"] and s["lesson"] not in lessons:
            raise AuthoringError(f"{s['where']}: unknown lesson {s['lesson']}")
    for m in miscs.values():
        if m["concept"] not in known_concepts:
            raise AuthoringError(f"{m['where']}: unknown concept {m['concept']}")
        if m["skill"] and m["skill"] not in skills:
            raise AuthoringError(f"{m['where']}: unknown skill {m['skill']}")
        if m["lesson"] and m["lesson"] not in lessons:
            raise AuthoringError(f"{m['where']}: unknown lesson {m['lesson']}")
    for x in list(skills.values()) + list(miscs.values()):
        if x["lesson"] and x["section"] and x["section"] not in {s["id"] for s in lessons[x["lesson"]]["sections"]}:
            raise AuthoringError(f"{x['where']}: lesson {x['lesson']} has no section {x['section']}")
    qids, packages = set(), {}
    for l in lessons.values():
        if l["concept"] not in known_concepts:
            raise AuthoringError(f"{l['where']}: unknown concept {l['concept']}")
        body = {"prerequisites": [], "notesStatus": "AI_DRAFT", "kind": "BUILDER", "authorNote": AUTHOR_NOTE,
                "sections": [{k: s[k] for k in ("id", "title", "modes", "blocks")} for s in l["sections"]], "flashcards": l["cards"]}
        if not l["sections"]:
            raise AuthoringError(f"{l['where']}: lesson has no sections")
        packages[l["id"]] = {"lesson": {"id": l["id"], "version": l["version"], "subject": l["subject"], "conceptCode": l["concept"],
                                        "title": l["title"], "provenance": "AI_DRAFT", "body": body}, "questions": []}
    for b in banks:
        if b["lesson"] not in packages:
            raise AuthoringError(f"{b['where']}: bank refers to unknown lesson {b['lesson']}")
        if b["concept"] not in known_concepts:
            raise AuthoringError(f"{b['where']}: unknown concept {b['concept']}")
        for q in b["questions"]:
            if q["id"] in qids:
                raise AuthoringError(f"{q['where']}: duplicate question id {q['id']}")
            qids.add(q["id"])
            out = check_question(q, skills, miscs)
            if b["concept"] != packages[b["lesson"]]["lesson"]["conceptCode"]:
                out["conceptCode"] = b["concept"]
            packages[b["lesson"]]["questions"].append(out)
    clean = lambda d: {k: v for k, v in d.items() if k != "where"}
    return packages, [clean(s) for s in skills.values()], [clean(m) for m in miscs.values()]
