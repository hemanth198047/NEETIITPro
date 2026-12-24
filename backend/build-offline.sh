#!/usr/bin/env bash
# Thin wrapper kept for existing docs/scripts. The real build is the cross-platform `java backend/Build.java [test]`.
set -euo pipefail
cd "$(dirname "$0")/.."
exec java backend/Build.java "$@"
