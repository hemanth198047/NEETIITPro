#!/usr/bin/env python3
"""Tiny latency smoke (NOT a load test). Usage: smoke-latency.py [base_url] [requests] [concurrency]"""
import json, statistics, sys, time, urllib.request
from concurrent.futures import ThreadPoolExecutor
base = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080"; n = int(sys.argv[2]) if len(sys.argv) > 2 else 300; conc = int(sys.argv[3]) if len(sys.argv) > 3 else 10
req = urllib.request.Request(base + "/api/v1/auth/login", json.dumps({"email": "student@demo.neetiitpro.local", "password": "NEETIITPro#Dev2026"}).encode(), {"Content-Type": "application/json", "X-NeetIITPro-Client": "mobile"})
tok = json.load(urllib.request.urlopen(req))["token"]
def hit(path):
    r = urllib.request.Request(base + path, headers={"Authorization": "Bearer " + tok}); t = time.perf_counter()
    with urllib.request.urlopen(r) as x: x.read()
    return (time.perf_counter() - t) * 1000
for path in ["/api/v1/lessons", "/api/v1/lessons/lesson-phy-projectile", "/api/v1/practice/next", "/api/v1/dashboard"]:
    with ThreadPoolExecutor(conc) as ex: ms = sorted(ex.map(hit, [path] * n))
    print(f"{path:45s} n={n} conc={conc} p50={statistics.median(ms):6.1f}ms p95={ms[int(.95*n)-1]:6.1f}ms max={ms[-1]:6.1f}ms")
