#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
apk_dir="../app/build/outputs/apk/optimizedTest"
mkdir -p "$apk_dir"

# The two APKs have the same package name and may have different test signing keys.
# Start each test run with its own APK and clean application data.
for variant in baseline tuned; do
    if adb shell pm path nl.giejay.android.tv.immich.optimized | grep -q '^package:'; then
        adb uninstall nl.giejay.android.tv.immich.optimized
    fi
    rm -f "$apk_dir"/*.apk
    cp "../performance-apks/$variant/"*.apk "$apk_dir/"
    test "$(find "$apk_dir" -maxdepth 1 -name '*.apk' | wc -l)" -eq 1
    E2E_OPTIMIZED=1 PERF_TRIAL=1 PERF_BUILD="$variant" bash run-live-video-ci.sh performance
    adb shell am force-stop nl.giejay.android.tv.immich.optimized
done
