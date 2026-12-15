#!/usr/bin/env bash
# Shared environment loader for Unix scripts. Reads ../.env if present (copy it from .env.example).
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUN_DIR="$ROOT/.run"; mkdir -p "$RUN_DIR"
if [[ -f "$ROOT/.env" ]]; then set -a; source "$ROOT/.env"; set +a; fi
export APP_ENV="${APP_ENV:-dev}" PORT="${PORT:-8080}" DB_URL="${DB_URL:-jdbc:postgresql://localhost:5432/neetiitpro}"
export DB_USER="${DB_USER:-neetiitpro}" DB_PASSWORD="${DB_PASSWORD:-neetiitpro_dev_only}"
export SEED_DIR="${SEED_DIR:-$ROOT/content/seed}" WEB_DIST="${WEB_DIST:-$ROOT/frontend/web/dist}"
backend_cp() {
  if [[ -f "$ROOT/backend/target/classes/db/migration/index.txt" && -d "$ROOT/backend/target/lib" ]]; then
    echo "$ROOT/backend/target/classes:$ROOT/backend/target/lib/*"   # Maven build
  else
    echo "$ROOT/backend/build/classes:$ROOT/backend/build/lib/*"     # offline build (backend/build-offline.sh)
  fi
}
