#!/usr/bin/env bash
# Run from a dedicated checkout with Docker Compose and OpenSSL installed.
set -euo pipefail
cd "$(dirname "$0")/.."
host=${1:-}
if [[ ! $host =~ ^([a-z0-9]([a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,63}$ ]] &&
   [[ $host != localhost || ${GITHUB_ACTIONS:-} != true || ${COMPOSE_PROJECT_NAME:-} != ctcheck ]]; then
  echo 'Pass one DNS hostname without a scheme, path or port.' >&2
  exit 2
fi
umask 077
unset JWT_SECRET POSTGRES_PASSWORD PUBLIC_HOST
if [[ ! -e .env && ! -L .env ]]; then
  tmp=$(mktemp .env.vm.XXXXXX)
  trap 'rm -f "$tmp"' EXIT
  jwt=$(openssl rand -hex 48)
  db=$(openssl rand -hex 32)
  printf 'PUBLIC_HOST=%s\nJWT_SECRET=%s\nPOSTGRES_PASSWORD=%s\n' "$host" "$jwt" "$db" > "$tmp"
  ln "$tmp" .env
fi
if [[ ! -f .env || -L .env ]] || ! grep -Fxq "PUBLIC_HOST=$host" .env; then
  echo 'Existing .env does not match this hostname. No settings changed.' >&2
  exit 1
fi
compose=(docker compose --env-file .env -f compose.vm.yml --profile public)
"${compose[@]}" config --quiet
"${compose[@]}" up -d --build --wait --wait-timeout 180
if [[ $host != localhost ]]; then
  curl --fail --silent --show-error --retry 12 --retry-delay 5 --retry-all-errors \
    --max-time 10 "https://$host/actuator/health" |
    python3 -c 'import json,sys; sys.exit(0 if json.load(sys.stdin)["status"] == "UP" else 1)'
  echo "CloudTrim responded over HTTPS at https://$host"
fi
