#!/bin/sh
# Full local verification gate: hygiene/contract, router tests & mutations, Android tests, lint, APK, Android mutations.
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

python3 scripts/check_hygiene.py
sh router/test_leakguard.sh
sh router/test_router_suite.sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug -Pkotlin.compiler.execution.strategy=in-process --no-daemon --max-workers=2
python3 scripts/test_android_mutations.py

APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
if [ "${CHECK_RELEASE:-0}" = "1" ]; then
    ./gradlew :app:assembleRelease -Pkotlin.compiler.execution.strategy=in-process --no-daemon --max-workers=2
    APK="$ROOT/app/build/outputs/apk/release/app-release.apk"
fi
SIGNER=""
if [ -n "${ANDROID_HOME:-}" ] && [ -d "$ANDROID_HOME/build-tools" ]; then
    SIGNER=$(find "$ANDROID_HOME/build-tools" -name apksigner -type f 2>/dev/null | sort -V | tail -1 || true)
fi
[ -n "$SIGNER" ] || SIGNER=$(command -v apksigner 2>/dev/null || true)
if [ -n "$SIGNER" ] && [ -f "$APK" ]; then
    "$SIGNER" verify --print-certs "$APK" | head -3
fi
sha256sum "$APK"
