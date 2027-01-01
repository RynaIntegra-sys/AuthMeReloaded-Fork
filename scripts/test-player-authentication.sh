#!/usr/bin/env bash
set -Eeuo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TIMEOUT_SECONDS="${STARTUP_TIMEOUT_SECONDS:-360}"
CONTAINER_NAME="authme-player-e2e-$$"
WORK_DIR="$(mktemp -d)"
cleanup() {
  status=$?
  if (( status != 0 )) && docker inspect "$CONTAINER_NAME" >/dev/null 2>&1; then
    echo "Paper container logs (test failed):" >&2
    docker logs "$CONTAINER_NAME" 2>&1 || true
  fi
  docker rm -f "$CONTAINER_NAME" >/dev/null 2>&1 || true
  # The server runs as root in the container and may leave root-owned files
  # in the bind mount. Use sudo on hosted runners to remove those files.
  if command -v sudo >/dev/null 2>&1; then
    sudo rm -rf "$WORK_DIR"
  else
    rm -rf "$WORK_DIR"
  fi
  return "$status"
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
# Host networking avoids Docker's published-port forwarding path, which can
# be unavailable or unreliable on some hosted runner configurations.
docker run -d --name "$CONTAINER_NAME" --network host \
  -e EULA=TRUE -e TYPE=PAPER -e VERSION=1.21.11 \
  -e MEMORY=2G -e ONLINE_MODE=FALSE -e SERVER_PORT=25565 \
  -v "$WORK_DIR:/data" itzg/minecraft-server:java21-jdk >/dev/null
deadline=$((SECONDS + TIMEOUT_SECONDS))
# Do not use grep -q here: with pipefail it closes the pipe early, causing
# docker logs to receive SIGPIPE and making a successful match look failed.
until docker logs "$CONTAINER_NAME" 2>&1 | grep -E 'Done \(' >/dev/null; do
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
# A completed startup log is not sufficient: verify the listener is reachable
# before spending time installing the protocol client.
port_deadline=$((SECONDS + 30))
until (echo > /dev/tcp/127.0.0.1/25565) >/dev/null 2>&1; do
  if (( SECONDS >= port_deadline )); then
    docker logs "$CONTAINER_NAME" 2>&1
    echo "Paper reported ready but port 25565 is not reachable on the runner" >&2
    exit 1
  fi
  sleep 1
done
cd "$ROOT_DIR"
# 1.67.0 added the configuration-phase client-settings packet required by
# modern Paper servers; 1.68.0 includes that fix and supports 1.21.11.
npm install --no-save --no-package-lock minecraft-protocol@1.68.0 prismarine-nbt@2.10.0
node scripts/test-player-authentication.mjs
# Registration and login complete asynchronously after the client joins. Poll the
# authoritative server log rather than relying on chat packets sent during the
# configuration-to-play transition.
verification_deadline=$((SECONDS + 30))
while :; do
  SERVER_LOGS="$(docker logs "$CONTAINER_NAME" 2>&1)"
  if grep -F '[AuthMe] AuthMeE2E registered ' <<<"$SERVER_LOGS" >/dev/null \
      && grep -F '[AuthMe] AuthMeE2E logged in ' <<<"$SERVER_LOGS" >/dev/null; then
    break
  fi
  if (( SECONDS >= verification_deadline )); then
    printf '%s\n' "$SERVER_LOGS" >&2
    echo "The server did not confirm successful registration and login" >&2
    exit 1
  fi
  sleep 1
done
