#!/usr/bin/env bash
set -euo pipefail
dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
if [[ ! -f "$dir/.env" ]]; then echo 'Missing deploy/.env; copy .env.example and configure privately.' >&2; exit 1; fi
exec docker compose --project-name sannha --project-directory "$dir" --env-file "$dir/.env" -f "$dir/compose.yaml" "$@"
