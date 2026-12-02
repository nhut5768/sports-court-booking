#!/usr/bin/env bash
# Transactional online database backup, including stored_uploads BLOB originals.
# This is a database snapshot, not an atomic snapshot of filesystem uploads/TLS.
set -euo pipefail
source "$(dirname "$0")/common.sh"
ops_lock
[[ $# == 0 ]] || { echo 'Usage: backup-online.sh' >&2; exit 1; }
[[ -n "$(dc ps --status running -q mysql)" ]] || { echo 'MySQL must already be running.' >&2; exit 1; }
umask 077
root="${BACKUP_ROOT:-$DEPLOY_DIR/backups}"
mkdir -p -- "$root"
out="$(mktemp -d "$root/online-$(date -u +%Y%m%dT%H%M%SZ).XXXXXX")"
# A single-transaction dump requires every application table to use InnoDB.
nontransactional="$(dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root -N -B -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=\"sports_court_booking\" AND table_type=\"BASE TABLE\" AND engine<>\"InnoDB\";"')"
[[ "$nontransactional" == 0 ]] || { echo 'Nontransactional tables found; online snapshot refused.' >&2; exit 1; }
dc exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -u root --single-transaction --quick --no-tablespaces --set-gtid-purged=OFF --skip-add-locks --hex-blob --column-statistics=0 --routines --events --triggers --default-character-set=utf8mb4 sports_court_booking' | gzip > "$out/database.sql.gz.partial"
gzip -t "$out/database.sql.gz.partial"
mv -- "$out/database.sql.gz.partial" "$out/database.sql.gz"
printf '%s\n' 'Online InnoDB database snapshot including stored_uploads. Filesystem/TLS are not part of this snapshot. Contains data present at backup time, including accounts later deleted. Do not restore over a live dataset.' > "$out/README.txt"
(cd "$out" && sha256sum database.sql.gz README.txt > SHA256SUMS && sha256sum -c SHA256SUMS)
printf '%s\n' 'ONLINE_DATABASE_BACKUP_COMPLETE' > "$out/COMPLETE.txt"
printf 'Online database backup complete: %s\n' "$out"
