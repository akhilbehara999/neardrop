#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
export JAVA_HOME="${JAVA_HOME:-$ROOT/tools/jdk}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$ROOT/tools/android/android-15"
OUT="$ROOT/android/build"
EXPECTED_CERT="${NEARDROP_EXPECTED_CERT_SHA256:-12c882878fa1d2edadcc335ac04d60e07fee0ab2a06fa42c9365426396957e97}"
package=com.ak.neardrop
if [[ "${NEARDROP_PREVIEW:-0}" == 1 ]]; then
    package=com.ak.neardrop.preview
fi
for variant in arm64-v8a armeabi-v7a x86_64 universal; do
    p="$OUT/NearDrop-0.6.3-$variant.apk"
    test -s "$p"
    "$BT/zipalign" -c -P 16 4 "$p" >/dev/null
    cert=$("$BT/apksigner" verify --print-certs "$p" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
    [[ "$cert" == "$EXPECTED_CERT" ]] || { echo "Certificate mismatch for $variant"; exit 1; }
    badging=$("$BT/aapt" dump badging "$p")
    grep -Fq "package: name='$package' versionCode='13' versionName='0.6.3'" <<<"$badging"
    grep -Fxq "application-label:'NearDrop'" <<<"$badging"
    grep -Fq "sdkVersion:'28'" <<<"$badging"
    grep -Fq "targetSdkVersion:'35'" <<<"$badging"
    if [[ "$variant" == universal ]]; then
      for abi in arm64-v8a armeabi-v7a x86_64; do grep -Eq "^native-code:.*'$abi'" <<<"$badging"; done
    else
      grep -Fxq "native-code: '$variant'" <<<"$badging"
    fi
    python3 - "$p" "$variant" <<'PY'
import sys,zipfile,pathlib,struct
p,v=sys.argv[1:]
abis=['arm64-v8a','x86_64','armeabi-v7a'] if v=='universal' else [v]
expected={f'lib/{a}/{n}' for a in abis for n in ('libneardropjni.so','libneardropcore.so')}
with zipfile.ZipFile(p) as z:
    assert z.testzip() is None
    actual={i.filename for i in z.infolist() if i.filename.startswith('lib/') and i.filename.endswith('.so')}
    assert actual == expected,(actual,expected)
    for n in actual:
        data=z.read(n)
        assert data == pathlib.Path('shared/build/native',n[4:]).read_bytes(),n
        assert z.getinfo(n).compress_type==zipfile.ZIP_STORED
        with open(p,'rb') as f:
            f.seek(z.getinfo(n).header_offset+26)
            namelen,extralen=struct.unpack('<HH',f.read(4))
            start=z.getinfo(n).header_offset+30+namelen+extralen
            assert start%16384==0,f'{n}: {start}'
    assert 'classes.dex' in z.namelist()
    assert 'AndroidManifest.xml' in z.namelist()
PY
    echo "PASS $variant: version, SDK, certificate, ZIP data and 16 KiB native offsets"
    sha256sum "$p"
done
