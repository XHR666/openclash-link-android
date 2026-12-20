#!/bin/sh
# Local verification: unit tests, APK builds, signature, router state machine.
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon --max-workers=2
sh router/test_leakguard.sh
sh router/test_router_suite.sh

APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
if [ "${CHECK_RELEASE:-0}" = "1" ]; then
    ./gradlew :app:assembleRelease --no-daemon
    APK="$ROOT/app/build/outputs/apk/release/app-release.apk"
fi
SIGNER=$(find "${ANDROID_HOME}/build-tools" -name apksigner -type f 2>/dev/null | sort -V | tail -1)
if [ -n "$SIGNER" ] && [ -f "$APK" ]; then
    "$SIGNER" verify --print-certs "$APK" | head -3
fi
sha256sum "$APK"
