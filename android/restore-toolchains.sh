#!/usr/bin/env bash
# Host dev tools, no account access or signing key included.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TOOLS="$ROOT/tools"
mkdir -p "$TOOLS/android"
download() {
 local url="$1" file="$2" digest="$3" hashcmd="$4"
 if [[ ! -f "$file" ]] || ! echo "$digest  $file" | "$hashcmd" -c - >/dev/null 2>&1; then
   curl -fsSL --retry 2 "$url" -o "$file.tmp"
   mv "$file.tmp" "$file"
 fi
 echo "$digest  $file" | "$hashcmd" -c -
}
base=https://dl.google.com/android/repository
download "$base/platform-35_r02.zip" "$TOOLS/android/platform-35_r02.zip" 0bb560a90a7a2cbd0dd8348224d518b638fe7949 sha1sum
download "$base/build-tools_r35_linux.zip" "$TOOLS/android/build-tools_r35_linux.zip" 2cfaa0bbb2336e9ec18ed3ecea84fa2e2af607bc sha1sum
download "$base/android-ndk-r27d-linux.zip" "$TOOLS/android/android-ndk-r27d-linux.zip" 22105e410cf29afcf163760cc95522b9fb981121 sha1sum
for a in platform-35_r02.zip build-tools_r35_linux.zip android-ndk-r27d-linux.zip; do unzip -q -o "$TOOLS/android/$a" -d "$TOOLS/android"; done
download 'https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_linux_hotspot_21.0.13.1_2.tar.gz' "$TOOLS/host-jdk.tar.gz" bb8a93f9ae6e7a693b2b721e85dbeff26ae1a77447985a8d7afcdd9c7cf6222e sha256sum
mkdir -p "$TOOLS/jdk-extract"
tar -xzf "$TOOLS/host-jdk.tar.gz" -C "$TOOLS/jdk-extract"
ln -sfn "jdk-extract/jdk-21.0.13.1+2" "$TOOLS/jdk"
url=https://github.com/WebAssembly/wabt/releases/download/1.0.42
download "$url/wabt-1.0.42-linux-x64.tar.gz" "$TOOLS/wabt-1.0.42-linux-x64.tar.gz" 84895407a6bbb80e918f33b16b2fb2206021c150b6bc9ff6f761263a745ab131 sha256sum
download "$url/wabt-1.0.42.tar.xz" "$TOOLS/wabt-1.0.42.tar.xz" a76cda3c174a43097863a07fc0b0c202f770f53e21806ea2636f167d1ffb1e30 sha256sum
mkdir -p "$TOOLS/wabt-bin" "$TOOLS/wabt-source"
tar -xzf "$TOOLS/wabt-1.0.42-linux-x64.tar.gz" -C "$TOOLS/wabt-bin" --strip-components=1
tar -xJf "$TOOLS/wabt-1.0.42.tar.xz" -C "$TOOLS/wabt-source" --strip-components=1
"$TOOLS/jdk/bin/javac" -version
"$TOOLS/wabt-bin/bin/wasm2c" --version
