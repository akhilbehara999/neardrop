#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
BASE="$PWD"
: "${BLOOD_HOME:=$BASE/tools/blood}"
: "${ANDROID_NDK_HOME:=$BASE/tools/android/android-ndk-r27d}"
: "${JAVA_HOME:=$BASE/tools/jdk}"
NDK="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
export PATH="$BLOOD_HOME:$NDK/bin:$JAVA_HOME/bin:$PATH" XDG_CACHE_HOME="/tmp/neardrop-blood-cache" ANDROID_NDK_HOME
mkdir -p shared/src/main/resources shared/build/native/arm64-v8a shared/build/include shared/build/classes
(cd blood && blood test --engine vm && blood check && blood lint && blood build --target wasm32-unknown --emit cdylib -o "$BASE/shared/src/main/resources/neardrop-core.wasm" && blood build --target android-arm64 --emit cdylib --emit-header "$BASE/shared/build/include/neardropcore.h" -o "$BASE/shared/build/native/arm64-v8a/libneardropcore.so")
"$NDK/bin/aarch64-linux-android28-clang" -O2 -shared -Wl,-z,max-page-size=16384 -Wl,-soname,libneardropjni.so -Ishared/build/include shared/native/bridge.c -Lshared/build/native/arm64-v8a -lneardropcore -o shared/build/native/arm64-v8a/libneardropjni.so
javac -encoding UTF-8 --release 8 -cp 'libs/*' -d shared/build/classes $(find shared/src/main/java -name '*.java')
cp shared/src/main/resources/neardrop-core.wasm shared/build/classes/
javac -cp 'libs/*:shared/build/classes' -d tests tests/PlannerSmoke.java tests/CoreSmoke.java
java -cp 'libs/*:shared/build/classes:tests' PlannerSmoke
java -cp 'libs/*:shared/build/classes:tests' CoreSmoke
