#!/usr/bin/env bash
# Compila y lanza ProtoTest.java contra la TV real, usando el AdbClient Kotlin
# que Gradle ya compiló. Uso:
#
#   ./test/run-prototest.sh [IP] [PUERTO]
#
# Requiere haber ejecutado antes: ./gradlew assembleDebug
set -euo pipefail

HOST="${1:-192.168.1.17}"
PORT="${2:-5555}"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CLASSES="$ROOT/app/build/tmp/kotlin-classes/debug"
OUT="$ROOT/app/build/tmp/prototest"

if [[ -z "${JAVA_HOME:-}" && -x "$HOME/.local/opt/jdk17/bin/java" ]]; then
    export JAVA_HOME="$HOME/.local/opt/jdk17"
fi
if [[ -n "${JAVA_HOME:-}" ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi

if ! command -v javac >/dev/null 2>&1; then
    echo "javac no está en el PATH. Define JAVA_HOME (JDK 17)." >&2
    exit 1
fi

if [[ ! -d "$CLASSES/com/joluvc01/tvremote/adb" ]]; then
    echo "No encuentro las clases compiladas en:" >&2
    echo "  $CLASSES" >&2
    echo "Ejecuta antes: ./gradlew assembleDebug" >&2
    exit 1
fi

GRADLE_CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib"
STDLIB="$(find "$GRADLE_CACHE" -name 'kotlin-stdlib-1.9.24.jar' -print -quit 2>/dev/null || true)"
if [[ -z "$STDLIB" ]]; then
    STDLIB="$(find "$GRADLE_CACHE" -name 'kotlin-stdlib-*.jar' 2>/dev/null | sort -V | tail -1 || true)"
fi
if [[ -z "$STDLIB" ]]; then
    echo "No encuentro kotlin-stdlib en la caché de Gradle ($GRADLE_CACHE)." >&2
    exit 1
fi

mkdir -p "$OUT"
echo "==> Compilando ProtoTest contra $CLASSES"
javac -encoding UTF-8 -cp "$CLASSES:$STDLIB" -d "$OUT" "$ROOT/test/ProtoTest.java"

echo "==> Probando la TV en $HOST:$PORT"
exec java -cp "$OUT:$CLASSES:$STDLIB" ProtoTest "$HOST" "$PORT"
