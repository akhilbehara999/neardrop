from pathlib import Path
from zipfile import ZipFile
from io import BytesIO
import subprocess
import sys
out=Path(sys.argv[1])
android_only = "--android-only" in sys.argv[2:]
version = "0.6.1" if android_only else "0.6.0"
apks=list(Path("android/build").glob(f"NearDrop-{version}-*.apk"))
assert len(apks)==4
for apk in apks:
    assert apk.read_bytes()==(out/apk.name).read_bytes()
    manifest=subprocess.check_output(["tools/android/android-15/aapt","dump","xmltree",str(apk),"AndroidManifest.xml"])
    for key in [b'MEDIA_PROJECTION',b'mediaProjection',b'CastActivity',b'CastCaptureService']:
        assert key not in manifest
    with ZipFile(apk) as z:
        dex=b''.join(z.read(n) for n in z.namelist() if n.endswith(".dex"))
        assert all(key not in dex for key in [b'CastActivity',b'CastCaptureService',b'CastSession',b'NDCAST',b'android/media/projection'])
        assert all(key in dex for key in [b"NDS1|",b"NEARDROP-CLIP-1",b"Scan QR" if android_only else b"Scan sender QR",b"ND-CLIP-LIVE-1",b"QuickTile",b"ClipHistory",b"Keep synced text",b"NEARDROP-BATCH-3"])
        if android_only:
            assert all(key in dex for key in [b"Browse files", b"Sync clipboard", b"Enter code", b"ScanGuide", b"Connect & send"])
            assert all(key not in dex for key in [b"Choose local network address", b"Stop receiving?"])
    print(apk.name,'verified')
if android_only:
    sys.exit(0)
with ZipFile(out/'NearDrop-0.6.0-Windows-x64.zip') as z:
    jar=z.read("NearDrop-0.6.0-Windows-x64/NearDrop.jar")
    assert jar==Path('desktop/build/NearDrop-0.6.0-Windows-x64/NearDrop.jar').read_bytes()
    with ZipFile(BytesIO(jar)) as app:
        names=app.namelist()
        assert any(n.endswith("/ClipHistory.class") for n in names)
        assert any(n.startswith("licenses/") for n in names)
        assert not any('Cast' in n or 'ExtendedDisplays' in n for n in names if n.endswith('.class'))
        assert any(n.endswith('/Radar.class') for n in names)
        data=b''.join(app.read(n) for n in names if n.endswith('.class'))
        assert b'NDCAST' not in data and b'NDS1|' in data and b'NEARDROP-CLIP-1' in data
    print("Verified portable archive, desktop classes and new protocol markers")
