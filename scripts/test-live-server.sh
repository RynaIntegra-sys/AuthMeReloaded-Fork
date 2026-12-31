#!/usr/bin/env bash
set -Eeuo pipefail

if [[ $# -ne 2 ]]; then
  echo "Usage: $0 <paper|folia|spigot|bungee|velocity> <plugin-jar>" >&2
  exit 2
fi

PLATFORM="$1"
PLUGIN_JAR="$(realpath "$2")"
SERVER_VERSION="${SERVER_VERSION:-1.21.11}"
SERVER_JAR="${SERVER_JAR:-}"
TIMEOUT_SECONDS="${STARTUP_TIMEOUT_SECONDS:-300}"
WORK_DIR="$(mktemp -d)"
CONTAINER_NAME="authme-live-${PLATFORM}-$$"
SERVER_PID=""

cleanup() {
  if [[ -n "$SERVER_PID" ]] && kill -0 "$SERVER_PID" 2>/dev/null; then
    kill "$SERVER_PID" 2>/dev/null || true
    wait "$SERVER_PID" 2>/dev/null || true
  fi
  if command -v docker >/dev/null 2>&1; then
    if [[ "$PLATFORM" == paper || "$PLATFORM" == folia ]]; then
      docker exec -u 0 "$CONTAINER_NAME" sh -c 'rm -rf /data/* /data/.[!.]* /data/..?*' >/dev/null 2>&1 || true
    fi
    docker rm -f "$CONTAINER_NAME" >/dev/null 2>&1 || true
  fi
  rm -rf "$WORK_DIR" 2>/dev/null || true
}
trap cleanup EXIT

if [[ ! -f "$PLUGIN_JAR" ]]; then
  echo "Plugin JAR not found: $PLUGIN_JAR" >&2
  exit 1
fi

echo "Testing AuthMe plugin loading: platform=$PLATFORM jar=$PLUGIN_JAR"

case "$PLATFORM" in
  paper|folia)
    command -v docker >/dev/null 2>&1 || { echo "Docker is required" >&2; exit 1; }
    mkdir -p "$WORK_DIR/plugins"
    cp "$PLUGIN_JAR" "$WORK_DIR/plugins/AuthMe.jar"
    if [[ "$PLATFORM" == "paper" ]]; then SERVER_TYPE=PAPER; else SERVER_TYPE=FOLIA; fi
    docker run -d --name "$CONTAINER_NAME" \
      -e EULA=TRUE -e TYPE="$SERVER_TYPE" -e VERSION="$SERVER_VERSION" \
      -e MEMORY=2G -e ONLINE_MODE=FALSE \
      -v "$WORK_DIR:/data" itzg/minecraft-server:java21-jdk >/dev/null
    LOG_SOURCE=docker
    ;;
  spigot)
    [[ -n "$SERVER_JAR" && -f "$SERVER_JAR" ]] || {
      echo "Set SERVER_JAR to the Spigot server JAR built by BuildTools" >&2
      exit 1
    }
    SERVER_JAR="$(realpath "$SERVER_JAR")"
    mkdir -p "$WORK_DIR/plugins"
    cp "$PLUGIN_JAR" "$WORK_DIR/plugins/AuthMe.jar"
    printf 'eula=true\n' > "$WORK_DIR/eula.txt"
    cat > "$WORK_DIR/server.properties" <<'PROPERTIES'
online-mode=false
server-port=25575
enable-query=false
enable-rcon=false
spawn-protection=0
PROPERTIES
    (
      cd "$WORK_DIR"
      java -Xms512M -Xmx2G -jar "$SERVER_JAR" --nogui
    ) > "$WORK_DIR/server.log" 2>&1 &
    SERVER_PID=$!
    LOG_SOURCE=file
    ;;
  bungee|velocity)
    command -v docker >/dev/null 2>&1 || { echo "Docker is required" >&2; exit 1; }
    mkdir -p "$WORK_DIR/plugins"
    cp "$PLUGIN_JAR" "$WORK_DIR/plugins/AuthMe.jar"
    if [[ "$PLATFORM" == "bungee" ]]; then
      SERVER_TYPE=BUNGEECORD
      PROXY_IMAGE=itzg/mc-proxy:java21
    else
      SERVER_TYPE=VELOCITY
      PROXY_IMAGE=itzg/mc-proxy:java25
    fi
    docker run -d --name "$CONTAINER_NAME" \
      -e TYPE="$SERVER_TYPE" -e MEMORY=1G \
      -v "$WORK_DIR/plugins:/plugins:ro" \
      "$PROXY_IMAGE" >/dev/null
    LOG_SOURCE=docker
    ;;
  *)
    echo "Unsupported platform: $PLATFORM" >&2
    exit 2
    ;;
esac

get_logs() {
  if [[ "$LOG_SOURCE" == docker ]]; then
    docker logs "$CONTAINER_NAME" 2>&1 || true
  else
    cat "$WORK_DIR/server.log" 2>/dev/null || true
  fi
}

PLUGIN_PATTERN='AuthMe .*successfully enabled|Enabled plugin AuthMe|Loaded plugin authmevelocity|Loaded plugin authme|Loaded plugin AuthMe'
ERROR_PATTERN='Could not load plugin|Error occurred while enabling AuthMe|Failed to load plugin|Exception in thread'

deadline=$((SECONDS + TIMEOUT_SECONDS))
while (( SECONDS < deadline )); do
  logs="$(get_logs)"
  if grep -Eiq "$ERROR_PATTERN" <<<"$logs"; then
    echo "$logs"
    echo "Server reported a plugin startup error" >&2
    exit 1
  fi

  if grep -Eiq "$PLUGIN_PATTERN" <<<"$logs"; then
    if [[ "$PLATFORM" == paper || "$PLATFORM" == folia || "$PLATFORM" == spigot ]]; then
      if grep -Eiq 'Done \(' <<<"$logs"; then
        echo "$logs" | grep -Ei 'AuthMe|Done \(' | tail -30
        echo "PASS: AuthMe enabled on $PLATFORM ($SERVER_VERSION)"
        exit 0
      fi
    else
      health="$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$CONTAINER_NAME" 2>/dev/null || true)"
      if [[ "$health" == healthy ]]; then
        echo "$logs" | grep -Ei 'AuthMe|Loaded plugin|Enabled plugin' | tail -30
        echo "PASS: AuthMe loaded and $PLATFORM became healthy"
        exit 0
      fi
    fi
  fi

  if [[ "$LOG_SOURCE" == docker ]]; then
    state="$(docker inspect --format '{{.State.Status}}' "$CONTAINER_NAME" 2>/dev/null || true)"
    if [[ "$state" != running && -n "$state" ]]; then
      echo "$logs"
      echo "Server container exited early (state=$state)" >&2
      exit 1
    fi
  elif [[ -n "$SERVER_PID" ]] && ! kill -0 "$SERVER_PID" 2>/dev/null; then
    echo "$logs"
    echo "Spigot process exited before plugin startup" >&2
    exit 1
  fi
  sleep 5
done

echo "$(get_logs)"
echo "Timed out waiting for AuthMe to load on $PLATFORM" >&2
exit 1
