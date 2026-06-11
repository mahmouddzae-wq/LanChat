#!/bin/bash
# LanChat GUI Client launcher
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$SCRIPT_DIR/build/libs/LanChat-1.0.0.jar"
FX_MODS="/usr/share/openjfx/lib"

if [ -f "$JAR" ]; then
    java \
      --module-path "$FX_MODS" \
      --add-modules javafx.controls,javafx.fxml,javafx.graphics,javafx.media \
      -jar "$JAR" "$@"
else
    echo "JAR not found. Run: ./gradlew build"
    exit 1
fi
