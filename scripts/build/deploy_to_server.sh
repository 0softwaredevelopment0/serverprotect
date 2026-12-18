#!/usr/bin/env bash
# Builds the ServerProtect plugin JAR and deploys the fresh JAR to the
# Minecraft server's plugins directory over SSH (key auth, no sudo needed).
#
# Pipeline:
#   1. rm -rf build/                            (always start from a clean artifact tree)
#   2. ./gradlew build -Pbranch=release         (compile + test + shaded jar into build/libs)
#   3. ssh: rm -f <remote>/ServerProtect-*.jar  (drop the old plugin jar before upload)
#   4. scp: upload build/libs/ServerProtect-<version>.jar
#   5. ssh: verify the remote plugin list
#
# The server is NOT restarted; restart it separately when convenient.
#
# Usage:
#   bash scripts/build/deploy_to_server.sh         # asks for confirmation
#   bash scripts/build/deploy_to_server.sh --yes   # no prompt
#
# Environment overrides:
#   SSH_KEY          login key (default: ~/.ssh/id_ed25519)
#   REMOTE_TARGET    ssh destination (default: user@rizer001.opik.net)
#   REMOTE_PLUGINS   remote plugins dir (default: /opt/mcservers/minecraft/plugins)
#
# The remote delete only touches ServerProtect-*.jar, so unrelated plugins in
# that directory are never affected.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"

REMOTE_TARGET="${REMOTE_TARGET:-user@rizer001.opik.net}"
REMOTE_PLUGINS="${REMOTE_PLUGINS:-/opt/mcservers/minecraft/plugins}"
KEY_PATH="${SSH_KEY:-$HOME/.ssh/id_ed25519}"

ASSUME_YES=0
for arg in "$@"; do
  case "$arg" in
    -y|--yes) ASSUME_YES=1 ;;
    -h|--help) sed -n '2,26p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown argument: $arg (try --help)" >&2; exit 2 ;;
  esac
done

if [[ ! -f "$KEY_PATH" ]]; then
  echo "[deploy] ERROR: SSH key not found at $KEY_PATH (set SSH_KEY to override)" >&2
  exit 1
fi

SSH_OPTS=(-o BatchMode=yes -o ConnectTimeout=30 -o StrictHostKeyChecking=accept-new)
SSH_OPTS+=(-i "$KEY_PATH" -o IdentitiesOnly=yes)

echo "[deploy] Target: $REMOTE_TARGET:$REMOTE_PLUGINS"

if [[ "$ASSUME_YES" != 1 ]]; then
  echo "[deploy] This will:"
  echo "           - delete the local build/ directory"
  echo "           - run ./gradlew build -Pbranch=release"
  echo "           - delete REMOTE $REMOTE_PLUGINS/ServerProtect-*.jar"
  echo "           - upload the freshly built ServerProtect-<version>.jar"
  echo "           - NOT restart the Minecraft server (restart it separately when needed)"
  read -r -p "[deploy] Continue? [y/N] " answer
  case "$answer" in
    y|Y|yes|YES) ;;
    *) echo "[deploy] Aborted."; exit 1 ;;
  esac
fi

# Fail before a long build if the host is unreachable or the key is rejected.
echo "[deploy] Checking SSH connectivity..."
ssh "${SSH_OPTS[@]}" "$REMOTE_TARGET" "test -d '$REMOTE_PLUGINS'" \
  || { echo "[deploy] ERROR: cannot access $REMOTE_PLUGINS on $REMOTE_TARGET" >&2; exit 1; }

echo "[deploy] Removing local build/ ..."
rm -rf build

echo "[deploy] Building (./gradlew build -Pbranch=release) ..."
./gradlew build -Pbranch=release

JAR_PATH="$(find build/libs -maxdepth 1 -type f -name 'ServerProtect-*.jar' \
  ! -name '*-sources.jar' ! -name '*-javadoc.jar' ! -name '*-plain.jar' -print | sort | tail -1)"
if [[ -z "$JAR_PATH" ]]; then
  echo "[deploy] ERROR: no ServerProtect-*.jar found in build/libs" >&2
  exit 1
fi

JAR_NAME="${JAR_PATH##*/}"
VERSION="${JAR_NAME#ServerProtect-}"
VERSION="${VERSION%.jar}"

echo "[deploy] Version $VERSION — JAR to upload:"
echo "           $JAR_NAME"

echo "[deploy] Deleting old remote ServerProtect-*.jar ..."
ssh "${SSH_OPTS[@]}" "$REMOTE_TARGET" "rm -f '$REMOTE_PLUGINS'/ServerProtect-*.jar"

echo "[deploy] Uploading ..."
scp "${SSH_OPTS[@]}" "$JAR_PATH" "$REMOTE_TARGET:$REMOTE_PLUGINS/"

echo "[deploy] Remote plugins directory now contains:"
ssh "${SSH_OPTS[@]}" "$REMOTE_TARGET" "ls -1 '$REMOTE_PLUGINS'/ServerProtect-*.jar | sed 's#.*/##'"

echo "[deploy] Done: version $VERSION deployed."
echo "[deploy] NOTE: the server was not restarted. Restart it when needed to load the new JAR."
