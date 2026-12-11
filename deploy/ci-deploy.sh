#!/usr/bin/env bash
# Called by the GitHub Actions deploy job over SSH:
#   bash ci-deploy.sh <image.tar.gz> <image-tag> <max-migration-version>
# Loads the image built in CI, backs up, swaps APP_IMAGE, waits for health and rolls back on any failure.
# Code-only releases: compose.yaml, Caddyfile and deploy/.env stay as they are on the VPS.
# Exit codes: 0 deployed, 10 refused before touching production, 20 failed and rolled back, 30 rollback failed.
set -euo pipefail
umask 077
[[ $# == 3 ]] || { echo 'Usage: ci-deploy.sh <image.tar.gz> <image-tag> <max-migration-version>' >&2; exit 10; }
archive=$1 image=$2 migration=$3
live=${SANNHA_LIVE:-/opt/sannha}
site=${SANNHA_SITE:-https://sannha.site}
[[ $image =~ ^sannha:ci-[0-9a-f]{7,40}$ ]] || { echo "Refusing unexpected image tag: $image" >&2; exit 10; }
[[ $migration =~ ^[0-9]+$ ]] || { echo 'Migration version must be a number' >&2; exit 10; }
here=$(cd -- "$(dirname -- "$0")" && pwd)
cd "$live"
exec 8>"$live/deploy/.ci-deploy.lock"
flock -n 8 || { echo 'Another CI deployment is running.' >&2; exit 10; }

say() { printf '[ci-deploy] %s\n' "$*"; }
health() { curl -fsS --max-time 20 "$site/health" >/dev/null && curl -fsS --max-time 30 -o /dev/null "$site/"; }

# ---- Checks that refuse before production is touched ----
avail_kb=$(df --output=avail -k /var/lib/docker | tail -1)
(( avail_kb > 3 * 1024 * 1024 )) || { say 'Less than 3 GB free on /var/lib/docker; refusing.'; exit 10; }
live_schema=$(bash deploy/compose.sh exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root -N -B sports_court_booking -e "SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1"')
say "Live schema V$live_schema, release migrations up to V$migration"
(( migration >= live_schema )) || { say "Release is older than production (V$migration < V$live_schema); refusing so production is not downgraded."; exit 10; }
old_line=$(grep -E '^APP_IMAGE=' deploy/.env)
[[ $(grep -cE '^APP_IMAGE=' deploy/.env) == 1 ]] || { say 'deploy/.env must contain exactly one APP_IMAGE line.'; exit 10; }
old_image_id=$(docker inspect sannha-app-1 --format '{{.Image}}')
say "Running now: ${old_line#APP_IMAGE=}"
gzip -t "$archive"
gunzip -c "$archive" | docker load
docker image inspect "$image" >/dev/null
bash deploy/preflight.sh >/dev/null

# ---- From here on, any failure rolls back ----
state=$(mktemp -d "${SANNHA_STATE_DIR:-/root}/sannha-ci-state.XXXXXX")
cp deploy/.env "$state/env-before"
rollback() {
  local code=$?
  trap - EXIT
  [[ $code == 0 ]] && { rm -rf "$state"; return; }
  say "Deployment failed (exit $code); rolling back to the previous image. The database is not restored."
  cp "$state/env-before" deploy/.env && chmod 600 deploy/.env
  if bash deploy/compose.sh up -d --no-deps --wait --wait-timeout 300 app caddy \
     && [[ $(docker inspect sannha-app-1 --format '{{.Image}}') == "$old_image_id" ]] && health; then
    say 'ROLLBACK_COMPLETED'; exit 20
  fi
  say 'ROLLBACK_FAILED: production needs manual attention.'; exit 30
}
trap rollback EXIT

backup_root=/var/backups/sannha/ci-${image#sannha:ci-}
BACKUP_ROOT="$backup_root" bash deploy/backup.sh
say "Backup written under $backup_root"

python3 - "$image" <<'PY'
import sys
from pathlib import Path
p = Path('deploy/.env'); lines = p.read_text().splitlines()
new = ["APP_IMAGE='" + sys.argv[1] + "'" if l.startswith('APP_IMAGE=') else l for l in lines]
p.write_text('\n'.join(new) + '\n'); p.chmod(0o600)
PY
bash deploy/preflight.sh >/dev/null
bash deploy/compose.sh up -d --no-deps --wait --wait-timeout 300 app
bash deploy/compose.sh up -d --no-deps --wait --wait-timeout 180 caddy
for attempt in 1 2 3 4 5 6; do health && break; (( attempt < 6 )) || false; sleep 10; done
say "DEPLOYED $image"

# Keep the three newest CI images plus whatever is running; never touch volumes or non-CI images.
running=$(docker inspect sannha-app-1 --format '{{.Config.Image}}')
docker images 'sannha' --format '{{.CreatedAt}}|{{.Repository}}:{{.Tag}}' | grep '|sannha:ci-' | sort -r | tail -n +4 | cut -d'|' -f2 \
  | while read -r old; do [[ $old == "$running" ]] || docker image rm "$old" >/dev/null 2>&1 || true; done
# Untagged layers left by replaced images, and build cache from manual builds on this host (CI images arrive via
# docker load, so CI itself adds none). Tagged images, the tools image and volumes are never touched.
docker image prune -f >/dev/null 2>&1 || true
docker builder prune -f --filter until=168h >/dev/null 2>&1 || true
# Backups: keep the newest 5 pre-deploy and 14 nightly complete copies; pre-* and incomplete ones are never deleted.
if [[ -f $here/prune-backups.sh ]]; then
  BACKUP_ROOT=/var/backups/sannha bash "$here/prune-backups.sh" | sed 's/^/[ci-deploy] backup /' || say 'Backup pruning failed; the deploy itself succeeded.'
fi
