#!/bin/bash
# LanChat Headless Server launcher
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$SCRIPT_DIR/build/libs/LanChat-1.0.0.jar"
PORT="${1:-9000}"

if [ -f "$JAR" ]; then
    java -jar "$JAR" --server --port "$PORT"
else
    echo "JAR not found. Run: ./gradlew build"
    exit 1
fi
