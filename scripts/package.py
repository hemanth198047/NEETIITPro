#!/usr/bin/env python3
"""Builds the download zip: all git-tracked files + .git history + the prebuilt web app (frontend/web/dist).
Excludes node_modules, build output, .run, backups, test results, secrets. Usage: python3 scripts/package.py [output.zip]"""
import os, pathlib, subprocess, sys, zipfile
root = pathlib.Path(__file__).resolve().parent.parent
out = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else root / "neetiitpro-download.zip")
dirty = subprocess.run(["git", "status", "--porcelain"], cwd=root, capture_output=True, text=True).stdout.strip()
if dirty: print("WARNING: uncommitted changes are NOT in .git history but tracked files on disk are included:\n" + dirty, file=sys.stderr)
files = subprocess.run(["git", "ls-files", "-z"], cwd=root, capture_output=True, text=True).stdout.split("\0")
paths = {f for f in files if f}
dist = root / "frontend/web/dist"
if not (dist / "index.html").exists(): sys.exit("Build the web app first: cd frontend/web && npm ci && npm run build")
for p in dist.rglob("*"):
    if p.is_file(): paths.add(str(p.relative_to(root)))
for p in (root / ".git").rglob("*"):
    if p.is_file(): paths.add(str(p.relative_to(root)))
prefix = "NEETIITPro/"
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for rel in sorted(paths):
        fp = root / rel
        if not fp.is_file() or any(x in rel.split("/") for x in ("node_modules", "__pycache__")): continue
        info = zipfile.ZipInfo(prefix + rel, date_time=(2026, 10, 3, 0, 0, 0))
        mode = 0o755 if os.stat(fp).st_mode & 0o111 else 0o644  # keep each file's real executable bit so git sees no change
        info.external_attr = (mode | 0o100000) << 16
        info.compress_type = zipfile.ZIP_DEFLATED
        z.writestr(info, fp.read_bytes())
print(f"{out} ({out.stat().st_size / 1e6:.1f} MB, {len(paths)} files)")
