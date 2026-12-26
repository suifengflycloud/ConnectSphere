#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JAR_FILE="$ROOT_DIR/backend/target/connectsphere.jar"

if [ ! -f "$JAR_FILE" ]; then
  echo "Executable JAR not found, building first..."
  bash "$ROOT_DIR/scripts/build.sh"
fi

PORT="${PORT:-18080}"
echo "Starting ConnectSphere on http://127.0.0.1:${PORT} ..."
exec java -jar "$JAR_FILE" --server.port="$PORT"
