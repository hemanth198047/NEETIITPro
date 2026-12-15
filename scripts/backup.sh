#!/usr/bin/env bash
# Logical backup of the database to backups/neetiitpro-<UTC timestamp>.dump (custom format, restorable with scripts/restore.sh).
set -euo pipefail
source "$(dirname "$0")/_env.sh"
DB="${DB_URL##*/}"; mkdir -p "$ROOT/backups"
OUT="$ROOT/backups/neetiitpro-$(date -u +%Y%m%dT%H%M%SZ).dump"
PGPASSWORD="$DB_PASSWORD" pg_dump -h localhost -U "$DB_USER" -Fc -f "$OUT" "$DB"
echo "Backup written: $OUT ($(du -h "$OUT" | cut -f1))"
