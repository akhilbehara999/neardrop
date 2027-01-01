#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
NATIVE="$ROOT/shared/native/wasm2c"
RUNTIME="$NATIVE/runtime"
CCROOT="$ROOT/tools/android/android-ndk-r27d/toolchains/llvm/prebuilt/linux-x86_64/bin"
CFLAGS=(-std=gnu11 -O2 -fPIC -DWASM_RT_USE_MMAP=0 -DWASM_RT_MEMCHECK_BOUNDS_CHECK=1 -DWASM_RT_SKIP_SIGNAL_RECOVERY=1 -DWASM_RT_ALLOW_SEGUE=0 -I"$NATIVE" -I"$RUNTIME" -I"$ROOT/shared/build/include")
for target in 'armeabi-v7a:armv7a-linux-androideabi28' 'x86_64:x86_64-linux-android28'; do
 abi="${target%%:*}"; triple="${target#*:}"; cc="$CCROOT/${triple}-clang"
 OUT="$ROOT/shared/build/native/$abi"
 mkdir -p "$OUT"
 "$cc" "${CFLAGS[@]}" -shared -Wl,-soname,libneardropcore.so -Wl,-z,max-page-size=16384 \
     -o "$OUT/libneardropcore.so" "$NATIVE/ndplan.c" "$NATIVE/compat_core.c" \
     "$RUNTIME/wasm-rt-impl.c" "$RUNTIME/wasm-rt-mem-impl.c" "$RUNTIME/wasm-rt-exceptions-impl.c" -lm
 "$cc" "${CFLAGS[@]}" -shared -Wl,-soname,libneardropjni.so -Wl,-z,max-page-size=16384 \
     -o "$OUT/libneardropjni.so" "$ROOT/shared/native/bridge.c" -L"$OUT" -lneardropcore
 "$CCROOT/llvm-strip" --strip-unneeded "$OUT/libneardropcore.so" "$OUT/libneardropjni.so"
done
