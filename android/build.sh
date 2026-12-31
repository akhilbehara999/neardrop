#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
export JAVA_HOME="$ROOT/tools/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$ROOT/tools/android/android-15"
SDK="$ROOT/tools/android/android-35/android.jar"
OUT="$ROOT/android/build"
mkdir -p "$OUT"/{classes,dex,assets,dexjars,lib/arm64-v8a}
rm -rf "$OUT/classes"; mkdir -p "$OUT/classes"
rm -f "$OUT/dex/"classes*.dex "$OUT/dexjars/"*.jar
NATIVE="$ROOT/shared/build/native/arm64-v8a"
for lib in libneardropcore.so libneardropjni.so; do
  test -s "$NATIVE/$lib"
  cp "$NATIVE/$lib" "$OUT/lib/arm64-v8a/$lib"
done
rm -f "$OUT/assets/neardrop-core.wasm"
"$BT/aapt2" compile --dir "$ROOT/android/src/main/res" -o "$OUT/resources.zip"
"$BT/aapt2" link -o "$OUT/base.apk" --manifest "$ROOT/android/src/main/AndroidManifest.xml" -I "$SDK" --min-sdk-version 28 --target-sdk-version 35 --version-code 2 --version-name 0.2.0 -A "$OUT/assets" "$OUT/resources.zip"
# Keep base class entries of multi-release libraries only. The Android runtime
# cannot load their desktop-specific versioned class entries.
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
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes*.dex)
(cd "$OUT" && zip -q -0 "$OUT/unsigned.apk" lib/arm64-v8a/*.so)
"$BT/zipalign" -P 16 -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KEY="$OUT/neardrop-test.jks"
if [[ ! -f "$KEY" ]]; then keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 3650 -alias neardrop -dname "CN=NearDrop Development" >/dev/null 2>&1; fi
"$BT/apksigner" sign --ks "$KEY" --ks-key-alias neardrop --ks-pass pass:android --key-pass pass:android --out "$OUT/NearDrop-0.2.0.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose "$OUT/NearDrop-0.2.0.apk"
"$BT/aapt" dump badging "$OUT/NearDrop-0.2.0.apk" | head -15
