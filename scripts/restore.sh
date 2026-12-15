#!/usr/bin/env bash
# Restores a dump into a NEW scratch database (default neetiitpro_restore_check) so production data is never overwritten by accident.
# Usage: scripts/restore.sh backups/neetiitpro-....dump [target_db_name]
set -euo pipefail
source "$(dirname "$0")/_env.sh"
FILE="${1:?usage: restore.sh <dump file> [target db]}"; TARGET="${2:-neetiitpro_restore_check}"
[[ "$TARGET" != "neetiitpro" ]] || { echo "Refusing to restore over the live 'neetiitpro' database. Restore to a scratch name, verify, then switch deliberately."; exit 1; }
export PGPASSWORD="$DB_PASSWORD"
psql -h localhost -U "$DB_USER" -d postgres -v ON_ERROR_STOP=1 -c "DROP DATABASE IF EXISTS \"$TARGET\"" -c "CREATE DATABASE \"$TARGET\""
pg_restore -h localhost -U "$DB_USER" -d "$TARGET" --no-owner "$FILE"
for t in users content_items question_versions test_attempts audit_log; do
  echo "$t: $(psql -h localhost -U "$DB_USER" -d "$TARGET" -Atc "SELECT count(*) FROM $t")"
done
echo "Restored into '$TARGET'."
