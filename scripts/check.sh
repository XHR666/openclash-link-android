#!/bin/sh
# Local verification: unit tests, APK builds, signature, router state machine.
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --no-daemon
sh router/test_leakguard.sh

APK="$ROOT/app/build/outputs/apk/release/app-release.apk"
SIGNER=$(find "${ANDROID_HOME}/build-tools" -name apksigner -type f 2>/dev/null | sort -V | tail -1)
if [ -n "$SIGNER" ]; then
    "$SIGNER" verify --print-certs "$APK" | head -3
else
    echo "apksigner not found under ANDROID_HOME" >&2
    exit 1
fi
sha256sum "$APK"
