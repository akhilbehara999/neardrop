#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"; mkdir -p libs
for item in 'com/google/zxing/core/3.5.3/core-3.5.3.jar' 'org/bouncycastle/bcprov-jdk18on/1.87/bcprov-jdk18on-1.87.jar' 'org/bouncycastle/bcpkix-jdk18on/1.87/bcpkix-jdk18on-1.87.jar' 'org/bouncycastle/bcutil-jdk18on/1.87/bcutil-jdk18on-1.87.jar' 'com/dylibso/chicory/runtime/1.6.1/runtime-1.6.1.jar' 'com/dylibso/chicory/wasm/1.6.1/wasm-1.6.1.jar'; do
 curl -fL --retry 2 "https://repo.maven.apache.org/maven2/$item" -o "libs/${item##*/}"
done
sha256sum -c deps-sha256.txt

# Retire the known prior NearDrop dependency versions only after verifying current jars.
rm -f libs/bcpkix-jdk18on-1.81.jar libs/bcprov-jdk18on-1.81.jar libs/bcutil-jdk18on-1.81.jar
