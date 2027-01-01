#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

(cd "$ROOT" && sha256sum -c deps-sha256.txt)
diff -u <(awk '{print $2}' "$ROOT/deps-sha256.txt" | sort) <(cd "$ROOT" && find libs -maxdepth 1 -type f -name '*.jar' | sort)
export JAVA_HOME="${JAVA_HOME:-$ROOT/tools/jdk}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$ROOT/tools/android/android-15"
SDK="$ROOT/tools/android/android-35/android.jar"
OUT="$ROOT/android/build"
VERSION_NAME=0.6.0
VERSION_CODE=10
ALL_ABIS=(arm64-v8a armeabi-v7a x86_64)
mkdir -p "$OUT"/{classes,dex,assets,dexjars}
rm -rf "$OUT/classes" "$OUT/assets" "$OUT/lib"
mkdir -p "$OUT/classes" "$OUT/assets/licenses" "$OUT/lib"
rm -f "$OUT/dex/"classes*.dex "$OUT/dexjars/"*.jar
# Real Blood wasm is mechanically translated for the additional ABIs, preserving
# planner semantics. ARM64 retains original Blood-native libraries.
# Use prebuilt libraries only after verifying the exact checkpoint hashes.
# Default retains the reproducible NDK build path.
if [[ "${NEARDROP_USE_PREBUILT:-0}" == 1 ]]; then
  sha256sum -c android/native-prebuilt-sha256.txt
else
  "$ROOT/shared/native/build-wasm-compat.sh"
fi
for abi in "${ALL_ABIS[@]}"; do
    NATIVE="$ROOT/shared/build/native/$abi"
    mkdir -p "$OUT/lib/$abi"
    for lib in libneardropcore.so libneardropjni.so; do
      test -s "$NATIVE/$lib"
      cp "$NATIVE/$lib" "$OUT/lib/$abi/$lib"
    done
done
cp "$ROOT"/licenses/* "$OUT/assets/licenses/"
"$BT/aapt2" compile --dir "$ROOT/android/src/main/res" -o "$OUT/resources.zip"
manifest="$ROOT/android/src/main/AndroidManifest.xml"
if [[ "${NEARDROP_PREVIEW:-0}" == 1 ]]; then
  # Keep the original Java component names and isolate preview data and URI grants.
  sed -e 's/package="com.ak.neardrop"/package="com.ak.neardrop.preview"/' \
      -e 's/android:name="\./android:name="com.ak.neardrop./g' \
      -e 's/com.ak.neardrop.received/com.ak.neardrop.preview.received/' \
      -e 's/android:label="NearDrop"/android:label="NearDrop Preview"/' \
      "$manifest" > "$OUT/AndroidManifest.xml"
  manifest="$OUT/AndroidManifest.xml"
fi
"$BT/aapt2" link -o "$OUT/base.apk" --manifest "$manifest" -I "$SDK" --min-sdk-version 28 --target-sdk-version 35 --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" -A "$OUT/assets" "$OUT/resources.zip"
python3 - "$ROOT/libs" "$OUT/dexjars" <<'PY'
import zipfile,sys,pathlib
source,dest=map(pathlib.Path,sys.argv[1:])
for jar in source.glob('*.jar'):
    with zipfile.ZipFile(jar) as src,zipfile.ZipFile(dest/jar.name,'w',zipfile.ZIP_DEFLATED) as target:
        for p in src.namelist():
            if p.endswith('.class') and not p.startswith('META-INF/') and not p.endswith('module-info.class'):
                target.writestr(p,src.read(p))
PY
CLASSPATH="$SDK:$(find "$ROOT/libs" -name '*.jar' -printf '%p:' | sed 's/:$//')"
find "$ROOT/shared/src/main/java" "$ROOT/android/src/main/java" -name '*.java' > "$OUT/sources.txt"
javac -source 8 -target 8 -classpath "$CLASSPATH" -d "$OUT/classes" @"$OUT/sources.txt"
jar cf "$OUT/app.jar" -C "$OUT/classes" .
"$BT/d8" --min-api 28 --lib "$SDK" --output "$OUT/dex" "$OUT/app.jar" "$OUT/dexjars/"*.jar
KEY="${NEARDROP_SIGNING_KEY:-$OUT/neardrop-test.jks}"
if [[ ! -f "$KEY" ]]; then
    echo "Provide your private Android signing key at NEARDROP_SIGNING_KEY; refusing to silently replace the release certificate." >&2
    exit 1
fi
export NEARDROP_KEYSTORE_PASSWORD="${NEARDROP_KEYSTORE_PASSWORD:-android}"
export NEARDROP_KEY_PASSWORD="${NEARDROP_KEY_PASSWORD:-android}"
for variant in "${ALL_ABIS[@]}" universal; do
  unsigned="$OUT/unsigned-$variant.apk"; aligned="$OUT/aligned-$variant.apk"
  apk="$OUT/NearDrop-$VERSION_NAME-$variant.apk"
  rm -f "$unsigned" "$aligned" "$apk" "$apk.idsig"
  cp "$OUT/base.apk" "$unsigned"
  (cd "$OUT/dex" && zip -q "$unsigned" classes*.dex)
  if [[ "$variant" == universal ]]; then
    (cd "$OUT" && zip -q -0 "$unsigned" lib/*/*.so)
  else
    (cd "$OUT" && zip -q -0 "$unsigned" lib/"$variant"/*.so)
  fi
  "$BT/zipalign" -P 16 -f 4 "$unsigned" "$aligned"
  "$BT/apksigner" sign --ks "$KEY" --ks-key-alias "${NEARDROP_KEY_ALIAS:-neardrop}" --ks-pass env:NEARDROP_KEYSTORE_PASSWORD --key-pass env:NEARDROP_KEY_PASSWORD --out "$apk" "$aligned"
  "$BT/apksigner" verify "$apk"
  "$BT/zipalign" -c -P 16 4 "$apk" >/dev/null
  "$BT/aapt" dump badging "$apk" | grep -E '^(package:|sdkVersion:|targetSdkVersion:|native-code:)'
  sha256sum "$apk"
done
