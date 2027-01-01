#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
N="$ROOT/shared/native/wasm2c"; R="$N/runtime"
OUT="$ROOT/android/build/hostcompat"
JDK="${JAVA_HOME:-$ROOT/tools/jdk}"
mkdir -p "$OUT"
CFLAGS=(-std=gnu11 -O2 -fPIC -DWASM_RT_USE_MMAP=0 -DWASM_RT_MEMCHECK_BOUNDS_CHECK=1 -DWASM_RT_SKIP_SIGNAL_RECOVERY=1 -DWASM_RT_ALLOW_SEGUE=0 -I"$N" -I"$R" -I"$ROOT/shared/build/include")
gcc "${CFLAGS[@]}" -shared -Wl,-soname,libneardropcore.so -o "$OUT/libneardropcore.so" "$N/compat_core.c" "$N/ndplan.c" "$R/wasm-rt-impl.c" "$R/wasm-rt-mem-impl.c" "$R/wasm-rt-exceptions-impl.c" -lm -pthread
gcc "${CFLAGS[@]}" -shared -Wl,-soname,libneardropjni.so -I"$JDK/include" -I"$JDK/include/linux" -o "$OUT/libneardropjni.so" "$ROOT/shared/native/bridge.c" -L"$OUT" -lneardropcore
"$JDK/bin/javac" --release 17 -cp "$ROOT/libs/*" -d "$OUT" "$ROOT/shared/src/main/java/com/ak/neardrop/core/ChunkPlan.java" "$ROOT/tests/WasmCompatSmoke.java"
cp "$ROOT/shared/src/main/resources/neardrop-core.wasm" "$OUT/"
LD_LIBRARY_PATH="$OUT" "$JDK/bin/java" -Djava.library.path="$OUT" -cp "$OUT:$ROOT/libs/*" WasmCompatSmoke
