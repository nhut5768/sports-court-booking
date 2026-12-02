#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/common.sh"
[[ $(stat -c '%a' "$DEPLOY_DIR/.env") == 600 ]] || { echo 'Run chmod 600 deploy/.env.' >&2; exit 1; }
docker info >/dev/null
dc config --quiet
# Keep resolved credentials in the pipe, never on stdout or in a generated file.
dc config --format json | python3 "$DEPLOY_DIR/check-config.py"
df -h "$DEPLOY_DIR" /var/lib/docker
echo 'Preflight passed. This does not verify provider credentials, DNS, SMTP reachability or issue a TLS certificate.'
