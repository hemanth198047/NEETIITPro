#!/usr/bin/env python3
"""Concurrency stress test for the assessment lifecycle (DEV DATABASE ONLY; creates and then deletes synthetic students).

Workload per virtual student (all students run concurrently, bounded by --concurrency):
  start attempt -> answer every question (autosave PUT) -> repeat each autosave once (duplicate/retry) ->
  submit TWICE at the same instant (double-click / retry) -> read the result.
Checks: every request succeeds; the two concurrent submits return the same stored score; every student who gave the same answers
has exactly the same score; each student ends with exactly one attempt row; no attempt is left IN_PROGRESS.
Usage: stress-attempts.py [--students 100] [--concurrency 25] [--base http://localhost:8080] [--test demo-mixed-short-01]
"""
import argparse, uuid, hashlib, json, os, secrets, statistics, subprocess, sys, threading, time, urllib.request, urllib.error
from concurrent.futures import ThreadPoolExecutor

ap = argparse.ArgumentParser()
ap.add_argument("--students", type=int, default=100); ap.add_argument("--concurrency", type=int, default=25)
ap.add_argument("--base", default="http://localhost:8080"); ap.add_argument("--test", default="demo-mixed-short-01")
ap.add_argument("--db", default="neetiitpro")
a = ap.parse_args()
if a.db not in ("neetiitpro", "neetiitpro_test"): sys.exit("refusing to touch database " + a.db)
ENV = {**os.environ, "PGPASSWORD": os.environ.get("DB_PASSWORD", "neetiitpro_dev_only")}
def psql(sql):
    r = subprocess.run(["psql", "-h", "localhost", "-U", "neetiitpro", "-d", a.db, "-v", "ON_ERROR_STOP=1", "-Atq", "-c", sql], capture_output=True, text=True, env=ENV)
    if r.returncode: sys.exit("psql failed: " + r.stderr)
    return r.stdout.strip()

DOMAIN = "load.neetiitpro.local"
def cleanup():
    psql(f"""DELETE FROM attempt_regrades WHERE attempt_id IN (SELECT id FROM test_attempts WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@{DOMAIN}'));
      DELETE FROM attempt_events WHERE attempt_id IN (SELECT id FROM test_attempts WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@{DOMAIN}'));
      DELETE FROM attempt_responses WHERE attempt_id IN (SELECT id FROM test_attempts WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@{DOMAIN}'));
      DELETE FROM attempt_items WHERE attempt_id IN (SELECT id FROM test_attempts WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@{DOMAIN}'));
      DELETE FROM test_attempts WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@{DOMAIN}');
      DELETE FROM sessions WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@{DOMAIN}');
      DELETE FROM student_profiles WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@{DOMAIN}');
      DELETE FROM user_roles WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@{DOMAIN}');
      DELETE FROM users WHERE email LIKE '%@{DOMAIN}';""")
cleanup()
tokens = {}
vals = []
for i in range(a.students):
    t = secrets.token_urlsafe(32); tokens[i] = t
    vals.append((f"stress-{i:04d}@{DOMAIN}", hashlib.sha256(t.encode()).hexdigest()))
psql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, v.email, 'Stress ' || v.email, password_hash, 'ACTIVE' FROM users, (VALUES " + ",".join(f"('{e}')" for e, _ in vals) + ") AS v(email) WHERE users.email = 'student@demo.neetiitpro.local'")
psql("INSERT INTO user_roles(user_id, role) SELECT id, 'STUDENT' FROM users WHERE email LIKE '%@" + DOMAIN + "'")
psql("INSERT INTO student_profiles(user_id, exam_track, target_year, class_level, preferred_language, weekly_study_hours) SELECT u.id, p.exam_track, p.target_year, p.class_level, p.preferred_language, p.weekly_study_hours FROM users u, student_profiles p WHERE u.email LIKE '%@" + DOMAIN + "' AND p.user_id = (SELECT id FROM users WHERE email = 'student@demo.neetiitpro.local')")
psql("INSERT INTO sessions(token_hash, user_id, expires_at) SELECT m.h, u.id, now() + interval '1 hour' FROM users u JOIN (VALUES " + ",".join(f"('{e}','{h}')" for e, h in vals) + ") AS m(email, h) ON m.email = u.email")

lat = {"start": [], "autosave": [], "submit": [], "result": []}; errors = []; lock = threading.Lock(); scores = {}
def call(method, path, tok, body=None):
    req = urllib.request.Request(a.base + "/api/v1" + path, None if body is None else json.dumps(body).encode(), {"Authorization": "Bearer " + tok, "Content-Type": "application/json"}, method=method)
    t = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=60) as r: data = json.loads(r.read() or b"{}"); code = r.status
    except urllib.error.HTTPError as e: data = json.loads(e.read() or b"{}"); code = e.code
    return code, data, (time.perf_counter() - t) * 1000

def student(i):
    tok = tokens[i]
    try:
        code, att, ms = call("POST", f"/tests/{a.test}/attempts", tok)
        with lock: lat["start"].append(ms)
        if code not in (200, 201): raise RuntimeError(f"start {code} {att}")
        aid = att["attemptId"]; seq = 0
        for it in att["items"]:
            q = it["question"]; ans = {"value": "1"} if q["qtype"] == "NUMERIC" else {"selected": [q["options"][0]["id"]]}
            seq += 1; eid = str(uuid.uuid4())
            for _ in range(2):  # the second PUT is a retry of the same save (same sequence number and event id)
                code, r, ms = call("PUT", f"/attempts/{aid}/responses/{q['id']}", tok, {"answer": ans, "clientSeq": seq, "clientEventId": eid})
                with lock: lat["autosave"].append(ms)
                if code != 200: raise RuntimeError(f"autosave {code} {r}")
        out = []
        def sub():
            c, r, ms = call("POST", f"/attempts/{aid}/submit", tok)
            with lock: lat["submit"].append(ms)
            out.append((c, r))
        th = [threading.Thread(target=sub) for _ in range(2)]
        [t.start() for t in th]; [t.join() for t in th]
        if any(c != 200 for c, _ in out): raise RuntimeError(f"submit {[c for c, _ in out]} {out[0][1]}")
        s0, s1 = out[0][1]["result"]["total"]["score"], out[1][1]["result"]["total"]["score"]
        if s0 != s1: raise RuntimeError(f"double submit gave different scores {s0} vs {s1}")
        code, r, ms = call("GET", f"/attempts/{aid}", tok)
        with lock: lat["result"].append(ms)
        if code != 200 or r["result"]["total"]["score"] != s0: raise RuntimeError("result view differs from submit response")
        with lock: scores[i] = s0
    except Exception as e:
        with lock: errors.append(f"student {i}: {e}")

pid = None
try: pid = int(open(os.path.join(os.path.dirname(__file__), "..", ".run", "backend.pid")).read())
except Exception: pass
def cpu(pid):
    try: f = open(f"/proc/{pid}/stat").read().split(")")[-1].split(); return (int(f[11]) + int(f[12])) / os.sysconf("SC_CLK_TCK")
    except Exception: return None
c0 = cpu(pid) if pid else None; t0 = time.perf_counter()
with ThreadPoolExecutor(a.concurrency) as ex: list(ex.map(student, range(a.students)))
wall = time.perf_counter() - t0; c1 = cpu(pid) if pid else None

db_check = psql(f"SELECT count(*) || '|' || count(DISTINCT user_id) || '|' || count(*) FILTER (WHERE status = 'IN_PROGRESS') FROM test_attempts WHERE user_id IN (SELECT id FROM users WHERE email LIKE '%@{DOMAIN}')").split("|")
cleanup()
def pct(v, p): v = sorted(v); return v[min(len(v) - 1, int(len(v) * p))] if v else float("nan")
for e in errors[:5]: print("ERROR", e)
print(f"workload: {a.students} students, concurrency {a.concurrency}, test '{a.test}', each: start + {len(lat['autosave'])//max(1,len(scores) or 1)} autosaves + 2 simultaneous submits + result read")
print(f"wall time {wall:.1f}s | completed {len(scores)}/{a.students} | errors {len(errors)}" + (f" | server CPU {c1 - c0:.1f}s of {wall:.1f}s wall (1 vCPU shared with the load generator and PostgreSQL)" if c0 is not None and c1 is not None else ""))
total = sum(len(v) for v in lat.values()); print(f"requests {total} ({total / wall:.0f}/s)")
for k, v in lat.items(): print(f"  {k:9s} n={len(v):5d}" + (f" p50={statistics.median(v):7.1f}ms p95={pct(v, .95):7.1f}ms p99={pct(v, .99):7.1f}ms max={max(v):7.1f}ms" if v else " (no successful requests)"))
print(f"distinct scores among identical answer sets: {sorted(set(scores.values()))}")
print(f"DB: attempts={db_check[0]} distinct_users={db_check[1]} still_in_progress={db_check[2]}")
bad = errors or len(set(scores.values())) > 1 or db_check[0] != str(a.students) or db_check[2] != "0"
print("RESULT:", "FAIL" if bad else "PASS (all consistency checks held)")
sys.exit(1 if bad else 0)
