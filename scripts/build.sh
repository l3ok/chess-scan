#!/bin/sh
# Builds the release APK using the toolchain in ~/.chess-scan-tc (JDK 17, Gradle, Android SDK).
set -e
TC=${TC:-$HOME/.chess-scan-tc}
export JAVA_HOME=$TC/jdk PATH=$TC/jdk/bin:$PATH ANDROID_HOME=$TC/sdk
cd "$(dirname "$0")/.."
[ -f app/src/main/jniLibs/arm64-v8a/libstockfish.so ] || scripts/fetch-stockfish.sh
./gradlew -PappVersion="${1:-1}" testDebugUnitTest assembleRelease
cp app/build/outputs/apk/release/app-release.apk "chess-scan-v${1:-1}.apk"
