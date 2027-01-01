#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
NATIVE="$ROOT/shared/native/wasm2c"
WABT="$ROOT/tools/wabt-bin/bin/wasm2c"
[[ "$("$WABT" --version)" == "1.0.42" ]] || { echo 'Wrong WABT version; restore pinned tools.' >&2; exit 1; }
"$WABT" --module-name ndplan "$ROOT/shared/src/main/resources/neardrop-core.wasm" -o "$NATIVE/ndplan.c"
for f in wasm-rt.h wasm-rt-impl.h wasm-rt-impl.c wasm-rt-impl-tableops.inc wasm-rt-mem-impl.c wasm-rt-mem-impl-helper.inc wasm-rt-exceptions.h wasm-rt-exceptions-impl.c; do
 cp "$ROOT/tools/wabt-source/wasm2c/$f" "$NATIVE/runtime/"
done
cp "$ROOT/tools/wabt-source/LICENSE" "$ROOT/licenses/WABT-LICENSE.txt"
