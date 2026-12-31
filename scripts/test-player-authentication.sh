#!/usr/bin/env bash
set -Eeuo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TIMEOUT_SECONDS="${STARTUP_TIMEOUT_SECONDS:-360}"
CONTAINER_NAME="authme-player-e2e-$$"
WORK_DIR="$(mktemp -d)"
cleanup() {
  docker rm -f "$CONTAINER_NAME" >/dev/null 2>&1 || true
  rm -rf "$WORK_DIR"
}
trap cleanup EXIT
PLUGIN_JAR="${1:?Usage: $0 <paper-plugin-jar>}"
PLUGIN_JAR="$(realpath "$PLUGIN_JAR")"
[[ -f "$PLUGIN_JAR" ]] || { echo "Plugin JAR not found: $PLUGIN_JAR" >&2; exit 1; }
command -v docker >/dev/null
command -v node >/dev/null
command -v npm >/dev/null
mkdir -p "$WORK_DIR/plugins"
cp "$PLUGIN_JAR" "$WORK_DIR/plugins/AuthMe.jar"
docker run -d --name "$CONTAINER_NAME" -p 25565:25565 \
  -e EULA=TRUE -e TYPE=PAPER -e VERSION=1.21.11 \
  -e MEMORY=2G -e ONLINE_MODE=FALSE \
  -v "$WORK_DIR:/data" itzg/minecraft-server:java21-jdk >/dev/null
deadline=$((SECONDS + TIMEOUT_SECONDS))
until docker logs "$CONTAINER_NAME" 2>&1 | grep -Eq 'Done \('; do
  state="$(docker inspect --format '{{.State.Status}}' "$CONTAINER_NAME" 2>/dev/null || true)"
  if [[ "$state" != running ]]; then
    docker logs "$CONTAINER_NAME" 2>&1
    echo "Paper server exited before becoming ready" >&2
    exit 1
  fi
  if (( SECONDS >= deadline )); then
    docker logs "$CONTAINER_NAME" 2>&1
    echo "Timed out waiting for Paper" >&2
    exit 1
  fi
  sleep 5
done
cd "$ROOT_DIR"
npm install --no-save --no-package-lock minecraft-protocol@1.66.2
node scripts/test-player-authentication.mjs
