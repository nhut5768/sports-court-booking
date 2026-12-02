#!/usr/bin/env bash
# Consistent MySQL + uploads + TLS backup; no automatic deletion.
set -euo pipefail
source "$(dirname "$0")/common.sh"
ops_lock
[[ $# == 0 || ( $# == 1 && "$1" == --leave-stopped ) ]] || { echo 'Usage: backup.sh [--leave-stopped]' >&2; exit 1; }
[[ -n "$(dc ps --status running -q mysql)" ]] || { echo 'MySQL must already be running; no database was started.' >&2; exit 1; }
umask 077
root="${BACKUP_ROOT:-$DEPLOY_DIR/backups}"
mkdir -p -- "$root"
out="$(mktemp -d "$root/$(date -u +%Y%m%dT%H%M%SZ).XXXXXX")"
restart=()
for service in app caddy; do
  [[ -z "$(dc ps --status running -q "$service")" ]] || restart+=("$service")
done
restore_running() {
  local code=$?
  trap - EXIT
  if [[ ${1:-} != --leave-stopped && ${#restart[@]} -gt 0 ]]; then
    dc start "${restart[@]}" >/dev/null || { echo 'Backup finished/failed but original services could not restart.' >&2; exit 1; }
  fi
  exit "$code"
}
trap 'restore_running "${1:-}"' EXIT
if [[ ${#restart[@]} -gt 0 ]]; then dc stop "${restart[@]}"; fi
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -u root --single-transaction --quick --no-tablespaces --set-gtid-purged=OFF --skip-add-drop-table --skip-add-locks --hex-blob --column-statistics=0 --routines --events --triggers --default-character-set=utf8mb4 sports_court_booking' | gzip > "$out/database.sql.gz.partial"
gzip -t "$out/database.sql.gz.partial"
mv -- "$out/database.sql.gz.partial" "$out/database.sql.gz"
for pair in 'uploads /uploads' 'caddy-data /certificates' 'caddy-config /caddy-config'; do
  read -r name path <<< "$pair"
  dc --profile ops run --rm -T --no-deps tools pack "$path" > "$out/$name.tar.gz.partial"
  gzip -t "$out/$name.tar.gz.partial"
  mv -- "$out/$name.tar.gz.partial" "$out/$name.tar.gz"
done
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root -N -B sports_court_booking -e "SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1; SELECT COUNT(*),COALESCE(SUM(amount),0) FROM bookings;"' > "$out/database-summary.txt"
image_id="$(dc images -q app)"
printf '%s\n' "${image_id:-not-created}" > "$out/app-image-id.txt"
(cd "$out" && sha256sum database.sql.gz uploads.tar.gz caddy-data.tar.gz caddy-config.tar.gz database-summary.txt app-image-id.txt > SHA256SUMS)
printf '%s\n' 'Consistent SQL/uploads/TLS backup complete. Contains private user data and certificate keys. Restore only into a NEW dataset.' > "$out/COMPLETE.txt"
printf 'Backup complete: %s. Keep private and copy off this VPS.\n' "$out"
