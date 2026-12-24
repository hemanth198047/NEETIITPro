#!/usr/bin/env python3
"""Fails if a route registered in the backend is missing from packages/contracts/openapi.json (or vice versa)."""
import json, re, subprocess, sys, pathlib
root = pathlib.Path(__file__).resolve().parent.parent
code = set()
for f in (root / "backend/src/main/java").rglob("*.java"):
    for m, p in ((m.upper(), p) for m, p in re.findall(r'@(Get|Post|Put|Delete)Mapping\("([^"]+)"\)', f.read_text())):
        code.add((m.lower(), p[len("/api/v1"):]))
spec = json.loads((root / "packages/contracts/openapi.json").read_text())
doc = {(m, p) for p, ops in spec["paths"].items() for m in ops}
missing, extra = sorted(code - doc), sorted(doc - code)
for m, p in missing: print(f"MISSING in spec: {m.upper()} {p}")
for m, p in extra: print(f"STALE in spec:   {m.upper()} {p}")
print(f"{len(code)} routes in code, {len(doc)} in spec")
sys.exit(1 if missing or extra else 0)
