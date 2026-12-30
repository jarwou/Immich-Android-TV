#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
status=0
# Separate runner runs clear app data and create equivalent clean, isolated Immich stacks.
# Keep one emulator and execute serially, never measuring competing app processes.
E2E_OPTIMIZED=0 PERF_TRIAL=1 bash run-live-video-ci.sh performance || status=1
adb shell am force-stop nl.giejay.android.tv.immich.debug
E2E_OPTIMIZED=1 PERF_TRIAL=1 bash run-live-video-ci.sh performance || status=1
exit "$status"
