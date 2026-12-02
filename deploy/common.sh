#!/usr/bin/env bash
set -euo pipefail
DEPLOY_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
dc() { bash "$DEPLOY_DIR/compose.sh" "$@"; }
ops_lock() {
  umask 077
  exec 9>"$DEPLOY_DIR/.ops.lock"
  flock -n 9 || { echo 'Another backup/restore operation is active.' >&2; exit 1; }
}
