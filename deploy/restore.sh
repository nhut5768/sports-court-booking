#!/usr/bin/env bash
# Never deletes volumes or imports over an existing dataset.
set -euo pipefail
source "$(dirname "$0")/common.sh"
ops_lock
if [[ $# -lt 2 || $# -gt 3 ]]; then echo 'Usage: bash deploy/restore.sh BACKUP_DIR NEW_DATA_SET [--certificates]' >&2; exit 1; fi
export BACKUP_SOURCE="$(realpath "$1")"
export DATA_SET="$2"
[[ "$DATA_SET" =~ ^[a-z][a-z0-9_-]{0,31}$ ]] || { echo 'Invalid dataset name.' >&2; exit 1; }
[[ $# == 2 || "$3" == --certificates ]] || exit 1
[[ -z "$(dc ps --status running -q)" ]] || { echo 'Stop the entire stack before restoring. Nothing imported.' >&2; exit 1; }
for volume in "sannha_${DATA_SET}_mysql" "sannha_${DATA_SET}_uploads"; do
  if docker volume inspect "$volume" >/dev/null 2>&1; then echo 'Target dataset already exists; choose a NEW name. Nothing deleted.' >&2; exit 1; fi
done
dc --profile ops run --rm -T --no-deps tools verify /backup
dc up -d --wait --wait-timeout 180 mysql
tables="$(dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root -N -B -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=\"sports_court_booking\";"')"
[[ "$tables" == 0 ]] || { echo 'Target database is not empty; import refused.' >&2; exit 1; }
if [[ -f "$BACKUP_SOURCE/database.sql.gz" ]]; then
  gzip -dc -- "$BACKUP_SOURCE/database.sql.gz" | dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --default-character-set=utf8mb4 -u root sports_court_booking'
else
  dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --default-character-set=utf8mb4 -u root sports_court_booking' < "$BACKUP_SOURCE/database.sql"
fi
if [[ -f "$BACKUP_SOURCE/uploads.tar.gz" ]]; then
  dc --profile ops run --rm -T --no-deps tools unpack /backup/uploads.tar.gz /uploads
  dc --profile ops run --rm -T --no-deps tools verify-extracted /backup/uploads.tar.gz /uploads
elif [[ -f "$BACKUP_SOURCE/uploads.zip" ]]; then
  dc --profile ops run --rm -T --no-deps tools unpack /backup/uploads.zip /uploads
  dc --profile ops run --rm -T --no-deps tools verify-extracted /backup/uploads.zip /uploads
else
  dc --profile ops run --rm -T --no-deps tools init /uploads
fi
if [[ ${3:-} == --certificates ]]; then
  dc --profile ops run --rm -T --no-deps tools unpack /backup/caddy-data.tar.gz /certificates 0
  dc --profile ops run --rm -T --no-deps tools unpack /backup/caddy-config.tar.gz /caddy-config 0
fi
if [[ -f "$BACKUP_SOURCE/snapshot.json" ]]; then
  python3 "$DEPLOY_DIR/verify-restored.py" "$BACKUP_SOURCE/snapshot.json"
fi
echo 'Restored to a NEW dataset. Original volumes untouched. App/proxy remain stopped.'
echo "Set DATA_SET=$DATA_SET in deploy/.env, then run preflight and start the intended release."
