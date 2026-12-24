#!/usr/bin/env python3
"""Builds a small zip containing ONLY the files changed since a commit, with their folder paths, to copy over an existing NEETIITPro folder.
Usage: make-update.py <base-commit> <output.zip>   (deleted files are listed in UPDATE_NOTES.txt, not deleted automatically)"""
import pathlib, subprocess, sys, zipfile
root = pathlib.Path(__file__).resolve().parent.parent
base, out = sys.argv[1], pathlib.Path(sys.argv[2])
def git(*a): return subprocess.run(["git", *a], cwd=root, capture_output=True, text=True, check=True).stdout
changed = [l.split("\t") for l in git("diff", "--name-status", base, "HEAD").splitlines()]
keep = [c[-1] for c in changed if c[0][0] in "AMR"]; gone = [c[1] for c in changed if c[0][0] == "D"]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    for rel in keep:
        info = zipfile.ZipInfo("NEETIITPro/" + rel, date_time=(2026, 10, 3, 0, 0, 0)); info.external_attr = ((0o755 if (root / rel).stat().st_mode & 0o111 else 0o644) | 0o100000) << 16
        z.writestr(info, (root / rel).read_bytes(), zipfile.ZIP_DEFLATED)
    z.writestr("NEETIITPro/UPDATE_NOTES.txt", "Copy the files in this zip over the same paths in your NEETIITPro folder (replace when asked).\n\nFiles included:\n" + "\n".join("  " + k for k in keep) + ("\n\nFiles to delete by hand:\n" + "\n".join("  " + g for g in gone) if gone else "") + "\n")
print(f"{out} ({out.stat().st_size / 1024:.0f} KB): {len(keep)} files" + (f", {len(gone)} to delete" if gone else ""))
for k in keep: print("  " + k)
