#!/usr/bin/env bash
# JDK 21, Maven, Android SDK 35 and Linux x64 with native graphics support.
set -euo pipefail
cd "$(dirname "$0")/../.."
root=$PWD
out=$root/android/build/ui-tests
sdk=$root/tools/android/android-35/android.jar
mkdir -p "$out/classes" "$out/deps"
sha256sum -c deps-sha256.txt
if [[ ! -f android/build/hostcompat/libneardropjni.so ]]; then bash shared/native/test-wasm-compat.sh; fi
mvn -B -f android/ui-tests/pom.xml dependency:copy-dependencies -DoutputDirectory="$out/deps"
for archive in "$out"/deps/*.aar; do unzip -p "$archive" classes.jar >"${archive%.aar}.jar"; done
artifact=android-all-instrumented-15-robolectric-12650502-i7.jar
if [[ ! -s "$out/$artifact" ]]; then
  curl -fsSL --retry 3 "https://repo.maven.apache.org/maven2/org/robolectric/android-all-instrumented/15-robolectric-12650502-i7/$artifact" -o "$out/$artifact"
fi
mapfile -d '' sources < <(find android/src/main/java shared/src/main/java -name '*.java' -print0)
cp="$out/classes:$root/libs/*:$out/deps/*:$out/$artifact:$root/shared/src/main/resources"
javac -proc:none -cp "$sdk:$root/libs/*" -d "$out/classes" "${sources[@]}"
javac -proc:none -cp "$sdk:$cp" -d "$out/classes" android/ui-tests/UiTest.java
cd "$out"
LD_LIBRARY_PATH="$root/android/build/hostcompat:${LD_LIBRARY_PATH:-}" java -Djava.awt.headless=true -Drobolectric.offline=true -Drobolectric.dependency.dir="$out" -cp "$cp" org.junit.runner.JUnitCore com.ak.neardrop.UiTest
