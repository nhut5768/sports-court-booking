#!/usr/bin/env bash
# Keeps the newest complete backups under BACKUP_ROOT (default /var/backups/sannha) and deletes older ones:
#   ci-<commit>/            made by ci-deploy.sh before each deploy    keep KEEP_CI    (default 5)
#   <UTC time>Z.XXXXXX/     nightly sannha-backup.service              keep KEEP_DAILY (default 14)
# Never touches pre-* (taken by hand before big changes), incomplete backups or any other folder.
# Usage: prune-backups.sh [--dry-run]   (--dry-run only lists what would be deleted)
set -euo pipefail
root="${BACKUP_ROOT:-/var/backups/sannha}"
keep_ci="${KEEP_CI:-5}"
keep_daily="${KEEP_DAILY:-14}"
dry=0
[[ $# == 0 ]] || [[ $# == 1 && $1 == --dry-run ]] || { echo 'Usage: prune-backups.sh [--dry-run]' >&2; exit 1; }
[[ ${1:-} == --dry-run ]] && dry=1
[[ $keep_ci =~ ^[1-9][0-9]*$ && $keep_daily =~ ^[1-9][0-9]*$ ]] || { echo 'KEEP_CI and KEEP_DAILY must be whole numbers >= 1' >&2; exit 1; }
[[ -d $root ]] || exit 0

complete() { [[ -n "$(find "$1" -maxdepth 2 -name COMPLETE.txt -print -quit)" ]]; }

# Newest first by modification time (ci-<commit> names do not sort by date); only complete backups count.
prune() {
  local keep=$1 pattern=$2 kept=0 dir
  while IFS= read -r dir; do
    complete "$dir" || continue
    kept=$((kept + 1))
    (( kept > keep )) || continue
    if (( dry )); then echo "would delete ${dir##*/}"; else rm -rf -- "$dir"; echo "deleted ${dir##*/}"; fi
  done < <(find "$root" -mindepth 1 -maxdepth 1 -type d -name "$pattern" -printf '%T@ %p\n' | sort -rn | cut -d' ' -f2-)
}

prune "$keep_ci" 'ci-*'
prune "$keep_daily" '20[0-9][0-9][01][0-9][0-3][0-9]T*Z.*'
