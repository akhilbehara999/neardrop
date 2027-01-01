#!/usr/bin/env bash
# Local synthetic files only. Run on a dedicated test machine with JDK 17+.
set -euo pipefail
cd "$(dirname "$0")/.."
case "${1:-}" in
  bulk) suite=BulkSmoke; option=-Dnear.files=10000 ;;
  sparse1GiB) suite=LargeSmoke; option=-Dnear.mib=1024; sparse=true ;;
  1GiB) suite=LargeSmoke; option=-Dnear.mib=1024 ;;
  10GiB) suite=LargeSmoke; option=-Dnear.mib=10240 ;;
  50GiB) suite=LargeSmoke; option=-Dnear.mib=51200 ;;
  *) echo "Usage: bash tests/soak.sh bulk|sparse1GiB|1GiB|10GiB|50GiB" >&2; exit 2 ;;
esac
sha256sum -c deps-sha256.txt
scratch=$(mktemp -d "${TMPDIR:-/tmp}/near-soak.XXXXXXXX")
echo "Isolated test directory: $scratch"
trap 'rm -rf -- "$scratch"' EXIT
mapfile -d '' sources < <(find shared/src/main/java -name '*.java' -print0)
javac --release 17 -cp 'libs/*' -d "$scratch" "${sources[@]}" tests/{CoreSmoke,BulkSmoke,LargeSmoke}.java
java -ea -Xmx256m -Dnear.sparse="${sparse:-false}" -Djava.io.tmpdir="$scratch" "$option" -cp "$scratch:libs/*:shared/src/main/resources" "$suite"
