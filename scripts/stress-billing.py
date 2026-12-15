#!/usr/bin/env python3
"""Concurrency test for the money paths (DEV DATABASE ONLY, APP_ENV=dev, sandbox provider; no money moves). Creates and then deletes synthetic students.

Per virtual student, all at once: the SAME checkout (same idempotency key) sent 3 times simultaneously; then the SAME signed
"payment succeeded" webhook delivered 3 times simultaneously plus one more with a different event id (a provider retry);
every 4th student also races another student for a single-use coupon.
Checks: one order per idempotency key; every paid order has exactly one invoice; invoice numbers are unique; each webhook event
is processed once; each student has exactly one paid subscription; a single-use coupon is redeemed exactly once.
Usage: stress-billing.py [--students 100] [--concurrency 25] [--base http://localhost:8080]
"""
import argparse, hashlib, hmac, json, os, secrets, subprocess, sys, threading, time, urllib.request, urllib.error, uuid
from concurrent.futures import ThreadPoolExecutor

ap = argparse.ArgumentParser()
ap.add_argument("--students", type=int, default=100); ap.add_argument("--concurrency", type=int, default=25)
ap.add_argument("--base", default="http://localhost:8080"); ap.add_argument("--db", default="neetiitpro")
ap.add_argument("--secret", default="sandbox-dev-webhook-secret")
a = ap.parse_args()
if a.db not in ("neetiitpro", "neetiitpro_test"): sys.exit("refusing to touch database " + a.db)
ENV = {**os.environ, "PGPASSWORD": os.environ.get("DB_PASSWORD", "neetiitpro_dev_only")}
def psql(sql):
    r = subprocess.run(["psql", "-h", "localhost", "-U", "neetiitpro", "-d", a.db, "-v", "ON_ERROR_STOP=1", "-Atq", "-c", sql], capture_output=True, text=True, env=ENV)
    if r.returncode: sys.exit("psql failed: " + r.stderr)
    return r.stdout.strip()

DOMAIN = "billload.neetiitpro.local"; U = f"(SELECT id FROM users WHERE email LIKE '%@{DOMAIN}')"
def cleanup():
    psql(f"""DELETE FROM subscription_members WHERE student_id IN {U}; DELETE FROM subscriptions WHERE user_id IN {U};
      DELETE FROM refunds WHERE order_id IN (SELECT id FROM orders WHERE user_id IN {U}); DELETE FROM invoices WHERE user_id IN {U};
      DELETE FROM webhook_events WHERE event_id LIKE 'evt_load_%'; DELETE FROM orders WHERE user_id IN {U}; DELETE FROM coupons WHERE code LIKE 'LOAD%';
      DELETE FROM sessions WHERE user_id IN {U}; DELETE FROM user_roles WHERE user_id IN {U}; DELETE FROM users WHERE email LIKE '%@{DOMAIN}';""")
cleanup()
tokens = {}; vals = []
for i in range(a.students):
    t = secrets.token_urlsafe(32); tokens[i] = t; vals.append((f"bill-{i:04d}@{DOMAIN}", hashlib.sha256(t.encode()).hexdigest()))
psql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, v.email, 'Load ' || v.email, password_hash, 'ACTIVE' FROM users, (VALUES " + ",".join(f"('{e}')" for e, _ in vals) + ") AS v(email) WHERE users.email = 'student@demo.neetiitpro.local'")
psql(f"INSERT INTO user_roles(user_id, role) SELECT id, 'STUDENT' FROM users WHERE email LIKE '%@{DOMAIN}'")
psql("INSERT INTO sessions(token_hash, user_id, expires_at) SELECT m.h, u.id, now() + interval '1 hour' FROM users u JOIN (VALUES " + ",".join(f"('{e}','{h}')" for e, h in vals) + ") AS m(email, h) ON m.email = u.email")
pairs = a.students // 4
for k in range(pairs):  # one single-use coupon per pair of racing students
    psql(f"INSERT INTO coupons(tenant_id, code, percent_off, max_redemptions) SELECT tenant_id, 'LOAD{k:04d}', 30, 1 FROM users WHERE email = 'student@demo.neetiitpro.local'")

lat = {"checkout": [], "webhook": []}; errors = []; lock = threading.Lock(); refused = []
def call(method, path, body=None, tok=None, headers=None, raw=None):
    h = {"Content-Type": "application/json", **(headers or {})}
    if tok: h["Authorization"] = "Bearer " + tok
    req = urllib.request.Request(a.base + "/api/v1" + path, raw if raw is not None else (None if body is None else json.dumps(body).encode()), h, method=method)
    t = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=60) as r: data = json.loads(r.read() or b"{}"); code = r.status
    except urllib.error.HTTPError as e: data = json.loads(e.read() or b"{}"); code = e.code
    return code, data, (time.perf_counter() - t) * 1000
def signed(event):
    raw = json.dumps(event).encode(); ts = int(time.time())
    sig = hmac.new(a.secret.encode(), f"{ts}.".encode() + raw, hashlib.sha256).hexdigest()
    return call("POST", "/billing/webhook/sandbox", raw=raw, headers={"X-Signature": f"t={ts},v1={sig}"})
def burst(n, fn):
    out = []; th = [threading.Thread(target=lambda: out.append(fn())) for _ in range(n)]
    [t.start() for t in th]; [t.join() for t in th]; return out

def student(i):
    tok = tokens[i]
    try:
        key = "load-" + uuid.uuid4().hex; body = {"planId": "student-monthly", "idempotencyKey": key}
        if i < 2 * pairs: body["couponCode"] = f"LOAD{i // 2:04d}"  # students 2k and 2k+1 race for coupon k
        res = burst(3, lambda: call("POST", "/billing/checkout", body, tok))
        with lock: lat["checkout"] += [ms for _, _, ms in res]
        if "couponCode" in body and all(c == 400 and d.get("error") == "COUPON_USED_UP" for c, d, _ in res):
            with lock: refused.append(i)
            return  # lost the race for the coupon: refused before paying, which is the correct outcome
        if any(c not in (200, 201) for c, _, _ in res): raise RuntimeError(f"checkout {[(c, d) for c, d, _ in res]}")
        ids = {d["orderId"] for _, d, _ in res}
        if len(ids) != 1: raise RuntimeError(f"same idempotency key created {len(ids)} orders")
        oid = ids.pop(); amount = res[0][1]["amountMinor"]; eid = "evt_load_" + uuid.uuid4().hex
        ev = {"id": eid, "type": "payment.succeeded", "data": {"orderId": oid, "amountMinor": amount}}
        hooks = burst(3, lambda: signed(ev)) + [signed({**ev, "id": eid + "_retry"})]
        with lock: lat["webhook"] += [ms for _, _, ms in hooks]
        if any(c != 200 for c, _, _ in hooks): raise RuntimeError(f"webhook {[(c, d) for c, d, _ in hooks]}")
    except Exception as e:
        with lock: errors.append(f"student {i}: {e}")

t0 = time.time()
with ThreadPoolExecutor(a.concurrency) as ex: list(ex.map(student, range(a.students)))
wall = time.time() - t0
def pct(xs, p): xs = sorted(xs); return xs[min(len(xs) - 1, int(p / 100 * len(xs)))] if xs else 0
print(f"workload: {a.students} students, concurrency {a.concurrency}, each: 3 identical checkouts at once + 3 identical webhooks at once + 1 retried webhook; {pairs} single-use coupons raced by 2 students each")
print(f"wall time {wall:.1f}s | errors {len(errors)}")
for k, v in lat.items(): print(f"  {k:9s} n={len(v):5d} p50={pct(v, 50):7.1f}ms p95={pct(v, 95):7.1f}ms p99={pct(v, 99):7.1f}ms")
for e in errors[:10]: print("  ERROR", e)
q = lambda s: psql(s)
checks = {
  "orders per student (expect 1 each)": q(f"SELECT count(*) FROM (SELECT user_id FROM orders WHERE user_id IN {U} GROUP BY user_id HAVING count(*) <> 1) x"),
  "paid orders without exactly one invoice": q(f"SELECT count(*) FROM orders o WHERE o.user_id IN {U} AND o.status = 'PAID' AND (SELECT count(*) FROM invoices i WHERE i.order_id = o.id) <> 1"),
  "duplicate invoice numbers": q("SELECT count(*) - count(DISTINCT number) FROM invoices"),
  "students without exactly one paid subscription (excluding coupon losers)": q(f"SELECT count(*) FROM orders o WHERE o.user_id IN {U} AND o.status = 'PAID' AND (SELECT count(*) FROM subscriptions s WHERE s.order_id = o.id) <> 1"),
  "webhook events stored more than once": q("SELECT count(*) - count(DISTINCT (provider, event_id)) FROM webhook_events WHERE event_id LIKE 'evt_load_%'"),
  "single-use coupons redeemed other than exactly once": q("SELECT count(*) FROM coupons WHERE code LIKE 'LOAD%' AND redeemed <> 1"),
  "orders marked FAILED after payment (would mean money taken without access)": q(f"SELECT count(*) FROM orders WHERE user_id IN {U} AND status = 'FAILED'"),
  "coupon pairs where both orders were paid": q(f"SELECT count(*) FROM (SELECT coupon_code FROM orders WHERE user_id IN {U} AND coupon_code LIKE 'LOAD%' AND status = 'PAID' GROUP BY coupon_code HAVING count(*) > 1) x"),
}
paid = q(f"SELECT count(*) FROM orders WHERE user_id IN {U} AND status = 'PAID'"); failed = q(f"SELECT count(*) FROM orders WHERE user_id IN {U} AND status = 'FAILED'")
print(f"DB: paid orders={paid} failed={failed} | students refused at checkout because the coupon was taken: {len(refused)} (expected {pairs})")
if len(refused) != pairs: errors.append(f"expected exactly one loser per coupon, got {len(refused)} for {pairs} coupons")
bad = {k: v for k, v in checks.items() if v != "0"}
for k, v in checks.items(): print(f"  {'ok ' if v == '0' else 'BAD'} {k}: {v}")
cleanup()
print("RESULT: " + ("PASS (all consistency checks held)" if not errors and not bad else "FAIL"))
sys.exit(0 if not errors and not bad else 1)
