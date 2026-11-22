#!/usr/bin/env bash
set -euo pipefail

# Password is prompted by mysql; never source the deployment .env as shell code.
root_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
seed_file="${AWARD_SEED_FILE:-$root_dir/.local/seed-awards.sql}"
: "${SEED_DB_HOST:?Set SEED_DB_HOST to the deployment database host}"
: "${SEED_DB_USER:?Set SEED_DB_USER to the initialization account}"
: "${SEED_DB_NAME:?Set SEED_DB_NAME to the deployment database name}"
if [[ ! -r "$seed_file" ]]; then
    printf 'Seed SQL not found: %s\n' "$seed_file" >&2
    exit 1
fi
command -v mysql >/dev/null || { echo 'MySQL client is required.' >&2; exit 1; }
printf 'Target: %s:%s/%s (user: %s)\n' "$SEED_DB_HOST" "${SEED_DB_PORT:-3306}" "$SEED_DB_NAME" "$SEED_DB_USER"
exec mysql --host="$SEED_DB_HOST" --port="${SEED_DB_PORT:-3306}" --user="$SEED_DB_USER" --password --default-character-set=utf8mb4 --database="$SEED_DB_NAME" < "$seed_file"
