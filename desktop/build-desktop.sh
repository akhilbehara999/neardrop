#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JDK_HOME:-$ROOT/tools/jdk}"

(cd "$ROOT" && sha256sum -c deps-sha256.txt)
diff -u <(awk '{print $2}' "$ROOT/deps-sha256.txt" | sort) <(cd "$ROOT" && find libs -maxdepth 1 -type f -name '*.jar' | sort)

FLAT="$ROOT/tools/desktop/flatlaf-3.6.2.jar"
if [[ ! -s "$FLAT" ]]; then
  mkdir -p "$ROOT/tools/desktop"
  curl -fsSL https://repo.maven.apache.org/maven2/com/formdev/flatlaf/3.6.2/flatlaf-3.6.2.jar -o "$FLAT"
fi
(cd "$ROOT" && sha256sum -c desktop/flatlaf.sha256)
BUILD="$ROOT/desktop/build"
CLASSES="$BUILD/classes"
OUT="$BUILD/NearDrop-0.6.2-Windows-x64"
mkdir -p "$BUILD"
if [[ ! -s "$ROOT/shared/src/main/resources/neardrop-core.wasm" ]]; then
  echo "Missing compiled Blood WASM: build the shared project first." >&2
  exit 1
fi
rm -rf "$CLASSES" "$OUT"
mkdir -p "$CLASSES" "$OUT/lib"
mapfile -d '' SOURCES < <(find "$ROOT/shared/src/main/java" "$ROOT/desktop/src" -name '*.java' -print0)
"$JDK/bin/javac" --release 17 -cp "$ROOT/libs/*" -d "$CLASSES" "${SOURCES[@]}"
cp -a "$ROOT/shared/src/main/resources/." "$CLASSES/"
cp "$FLAT" "$ROOT"/libs/*.jar "$OUT/lib/"
printf 'Manifest-Version: 1.0\nMain-Class: com.ak.neardrop.desktop.NearDrop\nClass-Path: ' > "$BUILD/Manifest.mf"
for dep in "$OUT"/lib/*.jar; do printf 'lib/%s ' "$(basename "$dep")"; done >> "$BUILD/Manifest.mf"
printf '\n\n' >> "$BUILD/Manifest.mf"
"$JDK/bin/jar" --create --file "$OUT/NearDrop.jar" --manifest "$BUILD/Manifest.mf" -C "$CLASSES" . -C "$ROOT" licenses
cp "$ROOT/desktop/NearDrop.cmd" "$ROOT/desktop/README.txt" "$OUT/"
"$JDK/bin/java" -Djava.awt.headless=true -jar "$OUT/NearDrop.jar" --self-test
# Runtime ZIP is downloaded from official Adoptium and its SHA-256 verified.
if [[ -s "$BUILD/runtime.zip" && -s "$BUILD/runtime-sha256" ]]; then
  echo "$(cat "$BUILD/runtime-sha256")  $BUILD/runtime.zip" | sha256sum -c
  mkdir -p "$BUILD/runtime-extract"
  unzip -q -o "$BUILD/runtime.zip" -d "$BUILD/runtime-extract"
  RUNTIME="$(find "$BUILD/runtime-extract" -mindepth 1 -maxdepth 1 -type d | head -n 1)"
  test -f "$RUNTIME/bin/javaw.exe"
  mv "$RUNTIME" "$OUT/runtime"
  cp "$BUILD/runtime-url" "$OUT/runtime-source-url.txt"
  cp "$BUILD/runtime-sha256" "$OUT/runtime-source-sha256.txt"
elif [[ -f "$BUILD/reused-runtime/bin/javaw.exe" ]]; then
  # Runtime byte-for-byte from the verified v0.2 release. Prefer it before network retrieval.
  cp -a "$BUILD/reused-runtime" "$OUT/runtime"
  if [[ -f "$BUILD/runtime-source-url.txt" ]]; then cp "$BUILD/runtime-source-url.txt" "$OUT/runtime-source-url.txt"; fi
  if [[ -f "$BUILD/runtime-source-sha256.txt" ]]; then cp "$BUILD/runtime-source-sha256.txt" "$OUT/runtime-source-sha256.txt"; fi
else
  echo "Windows x64 runtime not restored; aborting portable build" >&2
  exit 1
fi
(cd "$BUILD" && rm -f NearDrop-0.6.2-Windows-x64.zip && zip -q -r NearDrop-0.6.2-Windows-x64.zip NearDrop-0.6.2-Windows-x64)
