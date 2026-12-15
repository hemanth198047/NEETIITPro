#!/usr/bin/env bash
# DESTRUCTIVE (dev only): drops and recreates the public schema of the dev database. Refuses unless APP_ENV=dev and the DB name is neetiitpro or neetiitpro_test.
set -euo pipefail
source "$(dirname "$0")/_env.sh"
[[ "$APP_ENV" == "dev" ]] || { echo "Refusing: APP_ENV is $APP_ENV"; exit 1; }
DB="${DB_URL##*/}"; [[ "$DB" == "neetiitpro" || "$DB" == "neetiitpro_test" ]] || { echo "Refusing: unexpected database name '$DB'"; exit 1; }
read -r -p "Delete ALL data in database '$DB'? Type the database name to confirm: " ans; [[ "$ans" == "$DB" ]] || { echo "Cancelled."; exit 1; }
bash "$(dirname "$0")/stop.sh" || true
PGPASSWORD="$DB_PASSWORD" psql -h localhost -U "$DB_USER" -d "$DB" -v ON_ERROR_STOP=1 -c "DROP SCHEMA public CASCADE; CREATE SCHEMA public;"
echo "Reset done. Start the app (scripts/start.sh) to migrate and re-seed."
