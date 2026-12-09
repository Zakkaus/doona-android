#!/bin/bash
# Builds the honk-netstack criterion bench and the tcp_bulk example for aarch64-linux-android, and
# tcp_bulk natively for a sanity run, in the honk checkout at $HONK_DIR (required; it must carry the
# tcp_bulk example). Outputs land in $OUT (default android/scripts/out/): tcp_bulk, tcp_bulk-native,
# netstack-criterion and honk-commit (the revision they were built from).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
[ -n "${HONK_DIR:-}" ] || { echo "HONK_DIR must name a honk checkout" >&2; exit 1; }
repo="$(CDPATH='' cd -- "$HONK_DIR" && pwd)"
out="${OUT:-$here/out}"
. "$here/android-env.sh"

mkdir -p "$out"
cd "$repo"
target=aarch64-linux-android
artifact() {
    local name=$1
    shift
    cargo "$@" --message-format=json | jq -ner --arg name "$name" '
        [ inputs | select(.reason == "compiler-artifact" and .target.name == $name) | .executable | strings ]
        | if length == 1 then .[0] else error("expected one executable for " + $name) end'
}

android_exe=$(artifact tcp_bulk build --release -p honk-netstack --example tcp_bulk --target "$target")
native_exe=$(artifact tcp_bulk build --release -p honk-netstack --example tcp_bulk)
bench_exe=$(artifact stack bench -p honk-netstack --bench stack --no-run --target "$target")
cp "$android_exe" "$out/tcp_bulk"
cp "$native_exe" "$out/tcp_bulk-native"
cp "$bench_exe" "$out/netstack-criterion"
git -C "$repo" rev-parse HEAD > "$out/honk-commit"
file "$out/tcp_bulk" "$out/netstack-criterion"
echo "honk $(cat "$out/honk-commit")"
