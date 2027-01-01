#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
sha256sum -c deps-sha256.txt
sha256sum -c desktop/flatlaf.sha256
classes=$(mktemp -d)
trap 'rm -rf -- "$classes"' EXIT
cp="$classes:shared/src/main/resources:libs/*:tools/desktop/*"
mapfile -d '' sources < <(find shared/src/main/java desktop/src tests -name '*.java' -print0)
javac --release 17 -encoding UTF-8 -cp "$cp" -d "$classes" "${sources[@]}"
java -ea -Djava.awt.headless=true -cp "$cp" com.ak.neardrop.desktop.NearDrop --self-test
for file in tests/*Smoke.java; do
  testname=$(basename "$file" .java)
  package=$(sed -n 's/^package \(.*\);/\1./p' "$file")
  if [[ "$testname" == WasmCompatSmoke && ! -f android/build/hostcompat/libneardropjni.so ]]; then
    echo "SKIP $testname (host JNI libraries absent)"
    continue
  fi
  echo "Testing $testname"
  LD_LIBRARY_PATH="$PWD/android/build/hostcompat:${LD_LIBRARY_PATH:-}" timeout 180 java -Djava.io.tmpdir="$classes" -ea -Xmx512m -Djava.awt.headless=true -cp "$cp" "$package$testname"
done
