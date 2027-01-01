#!/usr/bin/env bash
# Build a genuine native Windows Setup EXE from a tested portable app directory.
# Usage: build-installer.sh PORTABLE_DIR VERSION OUTPUT_EXE
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
[[ $# == 3 ]] || { echo "Usage: $0 PORTABLE_DIR VERSION OUTPUT_EXE" >&2; exit 2; }
PORTABLE="$(cd "$1" && pwd)"
VERSION="$2"
OUTPUT="$(realpath -m "$3")"
[[ "$VERSION" =~ ^[0-9]{1,5}\.[0-9]{1,5}\.[0-9]{1,5}$ && "$OUTPUT" == *.exe ]] || { echo "Invalid version or EXE output" >&2; exit 2; }
[[ ! -e "$OUTPUT" ]] || { echo "Refusing to overwrite an existing installer: $OUTPUT" >&2; exit 2; }
TOOLS="${NEARDROP_NSIS_TOOLS:-$HERE/.tools}"
if [[ ! -x "$TOOLS/usr/bin/makensis" ]] ; then
  "$HERE/restore-installer-tools.sh" "$TOOLS"
fi
TOOLS="$(cd "$TOOLS" && pwd)"
export NSISDIR="$TOOLS/usr/share/nsis"
MAKENSIS="$TOOLS/usr/bin/makensis"
STAGE="$(mktemp -d -t neardrop-setup.XXXXXXXX)"
trap 'rm -rf "$STAGE"' EXIT
mkdir -p "$STAGE/payload" "$(dirname "$OUTPUT")"
SETUP_EXE="$STAGE/NearDrop-$VERSION-Windows-x64-Setup.exe"
python3 -I - "$PORTABLE" "$ROOT" "$STAGE" "$VERSION" <<'PY'
import pathlib, sys, zipfile, struct, hashlib, shutil
from PIL import Image
p,r,s=map(pathlib.Path,sys.argv[1:4])
version=sys.argv[4]
assert all(int(v)<=65535 for v in version.split(".")), "PE version component out of range"
for item in p.rglob('*'):
    assert not item.is_symlink(), f'Symlink in portable payload: {item.name}'
    assert item.is_file() or item.is_dir(), f'Unexpected payload item: {item.name}'
    assert all(c not in item.name for c in '\\"$\n\r<>:|?*') and not item.name.endswith((' ','.')), f'Unsafe payload name: {item.name}'
assert (p/'NearDrop.jar').is_file() and zipfile.is_zipfile(p/'NearDrop.jar'), "Missing app JAR"
with zipfile.ZipFile(p/'NearDrop.jar') as z:
    assert 'com/ak/neardrop/desktop/NearDrop.class' in z.namelist()
    assert b'Main-Class: com.ak.neardrop.desktop.NearDrop' in z.read('META-INF/MANIFEST.MF')
javaw=p/'runtime/bin/javaw.exe'
def machine(path):
    with path.open('rb') as f:
        assert f.read(2)==b'MZ', path
        f.seek(60);off=struct.unpack('<I',f.read(4))[0]
        f.seek(off);assert f.read(4)==b'PE\0\0', path
        return struct.unpack('<H',f.read(2))[0]
assert machine(javaw)==0x8664, 'Windows runtime must be x64'
assert (p/'runtime/release').is_file() and (p/'runtime/NOTICE').is_file(), 'Windows runtime incomplete'
allowed={'NearDrop.jar','NearDrop.cmd','README.txt','runtime-source-url.txt','runtime-source-sha256.txt','runtime','lib'}
assert {x.name for x in p.iterdir()}<=allowed, 'Unexpected portable root item (refusing to include unreviewed files)'
# Runtime manifest comes from the verified Temurin runtime distributed in v0.3.
# If a future JRE is intentionally upgraded, review its official digest and
# regenerate the manifest first. Reject extra/missing/changed files.
expected_runtime={}
for line in (r/'desktop/installer/runtime-sha256-tree.txt').read_text().splitlines():
    digest,name=line.split('  ',1)
    expected_runtime[name]=digest
actual_runtime={f.relative_to(p/'runtime').as_posix():hashlib.sha256(f.read_bytes()).hexdigest() for f in (p/'runtime').rglob('*') if f.is_file()}
assert actual_runtime==expected_runtime, 'Runtime files or SHA-256 values do not match the reviewed distribution'
# Require every shipped dependency JAR matches its reviewed source digest.
expected={}
for line in (r/'deps-sha256.txt').read_text().splitlines()+(r/'desktop/flatlaf.sha256').read_text().splitlines():
    digest, name=line.split()
    expected[pathlib.Path(name).name]=digest
assert {q.name for q in (p/'lib').iterdir()}==set(expected), 'Unreviewed files in dependency directory'
actual={q.name:hashlib.sha256(q.read_bytes()).hexdigest() for q in (p/'lib').glob('*.jar')}
assert expected==actual, f'Dependency digest mismatch: {set(expected)^set(actual)}'
shutil.copytree(p,s/'payload',dirs_exist_ok=True)
assert not (s/'payload'/'Uninstall.exe').exists(), 'Unexpected previous installer payload'
if (s/'payload'/'NearDrop.exe').exists(): (s/'payload'/'NearDrop.exe').unlink()
assert not (s/'payload'/'.neardrop-install').exists(), 'Unexpected install marker'
# Carry reviewed third-party license notices from source into the installer.
for notice in (r/'licenses').rglob('*'):
    assert not notice.is_symlink() and (notice.is_dir() or notice.suffix in {'.txt','.html','.md'}), 'Unexpected third-party notice path'
shutil.copytree(r/'licenses',s/'payload'/'licenses',dirs_exist_ok=True)
shutil.copy2(r/'desktop/installer/NSIS-NOTICES.txt',s/'payload/licenses/NSIS-NOTICES.txt')
# Reuse approved application artwork; ICO is generated only for build.
ico=Image.open(r/'android/src/main/res/drawable-nodpi/ic_neardrop.png').convert('RGBA')
ico.save(s/'app.ico',sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)],bitmap_format='bmp')
PY
"$MAKENSIS" -V2 -DAPP_ICON="$STAGE/app.ico" -DLAUNCHER_EXE="$STAGE/payload/NearDrop.exe" -DPRODUCT_VERSION="$VERSION" "$HERE/Launcher.nsi"
python3 -I - "$STAGE" <<'PY'
import pathlib,sys
root=pathlib.Path(sys.argv[1]);payload=root/'payload'
# Delete only files actually installed by this exact setup; directories are
# removed only if empty, so user files survive even inside the program folder.
directories=sorted((p for p in payload.rglob('*') if p.is_dir()),key=lambda p:(-len(p.parts),str(p)))
files=sorted(p for p in payload.rglob('*') if p.is_file())
def item(path):return '$INSTDIR\\'+str(path.relative_to(payload)).replace('/','\\')
remove=''.join(f'IfFileExists "{item(p)}" 0 +2\nDelete "{item(p)}"\n' for p in files)
remove+='IfErrors 0 +3\nMessageBox MB_OK|MB_ICONSTOP "Some NearDrop program files are in use. Close the app and run Uninstall again."\nAbort\n'
remove+=''.join(f'RMDir "{item(p)}"\n' for p in directories)
(root/'uninstall-list.nsh').write_text(remove,encoding='utf-8')
print(f'{len(files)} exact files in installer payload')
(root/'size-kb.txt').write_text(str((sum(p.stat().st_size for p in files)+1023)//1024))
PY
"$MAKENSIS" -V3 -DAPP_ICON="$STAGE/app.ico" -DINSTALLER_EXE="$SETUP_EXE" -DPRODUCT_VERSION="$VERSION" -DESTIMATED_KB="$(cat "$STAGE/size-kb.txt")" -DPAYLOAD_DIR="$STAGE/payload" -DUNINSTALL_LIST="$STAGE/uninstall-list.nsh" "$HERE/Setup.nsi"
# Extract native NSIS data and byte-verify all packaged user files.
SEVENZIP="$TOOLS/usr/lib/7zip/7z"
"$SEVENZIP" t "$SETUP_EXE" >/dev/null
"$SEVENZIP" x -y "-o$STAGE/extracted" "$SETUP_EXE" >/dev/null
python3 -I - "$STAGE" <<'PY'
import pathlib,sys,hashlib
root=pathlib.Path(sys.argv[1]);payload=root/'payload';extracted=root/'extracted'
for original in payload.rglob('*'):
    if original.is_file():
        rel=original.relative_to(payload)
        packaged=extracted/rel
        if not packaged.is_file(): raise SystemExit(f'Installer missing {rel}')
        if hashlib.sha256(original.read_bytes()).digest()!=hashlib.sha256(packaged.read_bytes()).digest():
            raise SystemExit(f'Installer payload mismatch: {rel}')
print("Native NSIS archive verified byte-for-byte.")
PY
mv "$SETUP_EXE" "$OUTPUT"
sha256sum "$OUTPUT"
echo "Setup EXE ready (unsigned; Windows installation and SmartScreen are not tested here)."
