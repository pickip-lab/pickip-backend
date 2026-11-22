#!/usr/bin/env bash
set -euo pipefail

release_sha="${1:?release SHA is required}"
archive="${2:?release archive is required}"
[[ "$release_sha" =~ ^[0-9a-f]{40}$ ]] || { echo 'Invalid release SHA' >&2; exit 1; }
[[ "${EUID}" -eq 0 ]] || { echo 'Run as root' >&2; exit 1; }
umask 077

root=/srv/pickip
release_dir="$root/releases/$release_sha"
env_file="$root/shared/deploy.env"
test -f "$env_file" || { echo 'Deployment env file is missing' >&2; exit 1; }
test -f "$archive" || { echo 'Release archive is missing' >&2; exit 1; }

previous_release=$(readlink -f "$root/current" 2>/dev/null || true)
rollback() {
  if [[ -n "$previous_release" && -f "$previous_release/deploy/gcp/compose.yaml" ]]; then
    echo "Release failed; restoring $previous_release" >&2
    docker compose --project-name gcp --env-file "$env_file" \
      -f "$previous_release/deploy/gcp/compose.yaml" up -d --build --remove-orphans || true
  fi
}
trap rollback ERR

mkdir -p "$release_dir"
tar -xzf "$archive" -C "$release_dir"
cd "$release_dir"

docker compose --project-name gcp --env-file "$env_file" -f deploy/gcp/compose.yaml config -q
docker compose --project-name gcp --env-file "$env_file" -f deploy/gcp/compose.yaml up -d --build --remove-orphans

api_host=$(sed -n 's/^API_HOST=//p' "$env_file" | tail -n 1)
test -n "$api_host" || { echo 'API_HOST is missing' >&2; exit 1; }
# Caddy may accept TCP before its TLS certificate is ready; retry handshake failures too.
curl --fail --silent --show-error --retry 18 --retry-delay 5 --retry-all-errors \
  --connect-timeout 5 --max-time 10 \
  --resolve "$api_host:443:127.0.0.1" "https://$api_host/actuator/health" >/dev/null

ln -sfn "$release_dir" "$root/current"
trap - ERR
rm -f "$archive"
echo "Activated backend release $release_sha"
