#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"; mkdir -p libs
for item in 'com/google/zxing/core/3.5.3/core-3.5.3.jar' 'org/bouncycastle/bcprov-jdk18on/1.81/bcprov-jdk18on-1.81.jar' 'org/bouncycastle/bcpkix-jdk18on/1.81/bcpkix-jdk18on-1.81.jar' 'org/bouncycastle/bcutil-jdk18on/1.81/bcutil-jdk18on-1.81.jar' 'com/dylibso/chicory/runtime/1.6.1/runtime-1.6.1.jar' 'com/dylibso/chicory/wasm/1.6.1/wasm-1.6.1.jar'; do
 curl -fL --retry 2 "https://repo.maven.apache.org/maven2/$item" -o "libs/${item##*/}"
done
sha256sum -c deps-sha256.txt
