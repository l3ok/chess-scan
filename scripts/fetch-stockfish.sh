#!/bin/sh
# Downloads the official Stockfish Android arm64 build and installs it as the bundled engine (libstockfish.so).
set -e
cd "$(dirname "$0")/.."
TAG=${1:-sf_19}
TMP=$(mktemp -d)
curl -fL -o "$TMP/sf.tgz" "https://github.com/official-stockfish/Stockfish/releases/download/$TAG/stockfish-android-arm64-universal.tar.gz"
tar xzf "$TMP/sf.tgz" -C "$TMP"
mkdir -p app/src/main/jniLibs/arm64-v8a
cp "$TMP"/stockfish/stockfish-android-arm64-universal app/src/main/jniLibs/arm64-v8a/libstockfish.so
rm -rf "$TMP"
echo "Installed $TAG engine ($(du -h app/src/main/jniLibs/arm64-v8a/libstockfish.so | cut -f1))"
