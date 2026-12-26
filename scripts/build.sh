#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
echo "==> [1/3] Building Vue 3 frontend..."
cd "$ROOT_DIR/frontend"
npm install
npm run build

echo "==> [2/3] Syncing frontend static bundle into Spring Boot resources..."
STATIC_DIR="$ROOT_DIR/backend/src/main/resources/static"
rm -rf "$STATIC_DIR"
mkdir -p "$STATIC_DIR"
cp -R "$ROOT_DIR/frontend/dist/"* "$STATIC_DIR/"

echo "==> [3/3] Packaging Spring Boot executable JAR..."
cd "$ROOT_DIR/backend"
mvn clean package -DskipTests

echo ""
echo "Build complete! Run with:"
echo "  java -jar $ROOT_DIR/backend/target/connectsphere.jar"
echo "Then open: http://127.0.0.1:18080"
