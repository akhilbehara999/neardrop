#!/usr/bin/env bash
# Restore official Debian 13 NSIS + 7-Zip without root.
set -euo pipefail
OUT="${1:-$(cd "$(dirname "$0")" && pwd)/.tools}"
mkdir -p "$OUT/packages"
OUT="$(cd "$OUT" && pwd)"
get() {
  local path="$1" sum="$2" name="${1##*/}"
  if [[ ! -f "$OUT/packages/$name" ]] || ! (cd "$OUT/packages"; printf '%s  %s\n' "$sum" "$name"|sha256sum -c --status); then
    curl --proto '=https' --tlsv1.2 -fLsS "https://deb.debian.org/debian/$path" -o "$OUT/packages/$name.part"
    printf '%s  %s\n' "$sum" "$OUT/packages/$name.part"|sha256sum -c
    mv "$OUT/packages/$name.part" "$OUT/packages/$name"
  fi
  printf '%s  %s\n' "$sum" "$OUT/packages/$name"|sha256sum -c
  dpkg-deb -x "$OUT/packages/$name" "$OUT"
}
# These exact hashes were read from the Debian 13 archive index verified against
# the Debian archive keyring. No installer tool binaries are committed.
get pool/main/n/nsis/nsis_3.11-1_amd64.deb e6eb6ffb70f0df09e95dedb2d2cf55ad3c2679f7c2ae357d0c00cc4c83178690
get pool/main/n/nsis/nsis-common_3.11-1_all.deb 103a3284c1a5356efa0aba90fdfc391c3cde8e7df8726377cef0f98471584047
get pool/main/7/7zip/7zip_25.01+dfsg-1~deb13u2_amd64.deb b2cb210bee3be6a10230b38b8645d71846d19364b157f44fd08e1a54cae1652f
NSISDIR="$OUT/usr/share/nsis" "$OUT/usr/bin/makensis" -VERSION
echo
