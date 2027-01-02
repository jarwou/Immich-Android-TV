#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
mkdir -p reports/diagnostics
rm -f "$RUNNER_TEMP/e2e-infra-failure" "$RUNNER_TEMP/e2e-started" "$RUNNER_TEMP/e2e-config-failure"
# Do not begin an Appium session during the burst of reconnects immediately after boot.
stable=0
for attempt in {1..60}; do
    if [[ "$(adb get-state 2>/dev/null || true)" == device ]] &&
       [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]; then
        stable=$((stable + 1))
        if (( stable >= 5 )); then break; fi
    else
        stable=0
    fi
    sleep 2
done
if (( stable < 5 )); then
    touch "$RUNNER_TEMP/e2e-infra-failure"
    echo "::error::Emulator did not stabilise"
    exit 1
fi
# Check the emulator can use the full host allocation before starting the
# real software encoder. Restricting QEMU to two CPUs caused decoder starvation.
if [[ -n "${E2E_IMMICH_CPUSET:-}" ]]; then
    python3 support/runner_cpu_partition.py --verify-tv
fi
# The alternative graphics experiment requires the active GLES adapter, not
# merely a requested emulator flag or the unused guest Vulkan implementation.
if [[ "${E2E_EMULATOR_GPU:-swiftshader}" == swangle ]]; then
    if ! adb shell wm size | tee reports/diagnostics/display-size.txt ||
       ! adb shell dumpsys SurfaceFlinger > reports/diagnostics/surface-flinger.txt; then
        touch "$RUNNER_TEMP/e2e-infra-failure"
        echo "::error::Could not inspect the emulator graphics adapter"
        exit 1
    fi
    if ! python3 support/verify_graphics_backend.py reports/diagnostics/surface-flinger.txt; then
        touch "$RUNNER_TEMP/e2e-config-failure"
        echo "::error::Requested ANGLE/SwiftShader GLES backend was not verified; playback tests not started"
        exit 1
    fi
fi
touch "$RUNNER_TEMP/e2e-started"

# Keep player and crash logs even if UiAutomator disconnects. Only collect relevant tags.
logfile="reports/diagnostics/logcat-$(date -u +%Y%m%dT%H%M%S).log"
(
    while true; do
        adb logcat -v threadtime -s VideoPlaybackSource:D SlideshowPreload:D VideoStartup:D LandscapeRotation:D ExoPlayerImplInternal:E AndroidRuntime:E MediaCodec:E >> "$logfile" 2>&1 || true
        sleep 1
    done
) &
logger_pid=$!
# Record when real HLS segments become available on the isolated test server.
# The software encoder shares the runner with the Android emulator.
encoder_pid=""
if [[ "${E2E_STRESS_MODE:-}" == live ]]; then
    (
        while true; do
            mapfile -t servers < <(docker ps -q --filter label=com.docker.compose.service=immich-server)
            if (( ${#servers[@]} == 1 )); then
                server="${servers[0]}"
                docker inspect --format 'Encoder CPU quota (NanoCPUs): {{.HostConfig.NanoCpus}}' "$server" || true
                docker inspect --format 'Encoder CPU set: {{.HostConfig.CpusetCpus}}' "$server" || true
                docker inspect --format 'Encoder CPU shares: {{.HostConfig.CpuShares}}' "$server" || true
                cat /proc/pressure/cpu || true
                docker exec "$server" find /data/encoded-video -type f -name 'seg_*.m4s' \
                    -printf 'SEGMENT %T@ %s %p\n' 2>/dev/null || true
                date -u +%FT%TZ
                docker top "$server" -eo pid,pcpu,args | grep '[f]fmpeg' || true
            fi
            sleep 3
        done
    ) >> reports/diagnostics/live-encoder.log 2>&1 &
    encoder_pid=$!
fi
cleanup() {
    if [[ -n "$encoder_pid" ]]; then
        pkill -P "$encoder_pid" 2>/dev/null || true
        kill "$encoder_pid" 2>/dev/null || true
    fi
    pkill -P "$logger_pid" 2>/dev/null || true
    kill "$logger_pid" 2>/dev/null || true
}
trap cleanup EXIT

# Use one emulator and one test-runner session per group. The pinned runner's
# --feature flag is a literal substring, so a dedicated subdirectory selects
# precisely the copied scenarios without changing their contents or assertions.
feature="${1:-live_video}"
if [[ "$feature" == regression-* ]]; then
    case "$feature" in
        regression-review) suites=(video_review review_album trash_video live_video vertical_video live_portrait_rotation landscape_rotation landscape_rotation_cold landscape_direct landscape_quality slideshow_chrome) ;;
        regression-legacy-live) suites=(live_video vertical_video) ;;
        regression-portrait) suites=(live_portrait_rotation landscape_rotation landscape_rotation_cold landscape_direct landscape_quality live_video vertical_video) ;;
        regression-scrub-videos) suites=(video_review asset_feeds) ;;
        regression-navigation) suites=(navigation settings_navigation content_focus timeline) ;;
        regression-albums) suites=(album_group_by_day album_item_count album_photo_layout album_picker_focus albums browse_album) ;;
        regression-browse) suites=(asset_feeds folders photo_search) ;;
        regression-overlays) suites=(camera_settings_overlay clock_overlay_transition merged_portraits overlay_editor overlay_on_request overlay_preload photo_time_overlay) ;;
        regression-slideshow) suites=(play_slideshow slideshow_keep_screen_on screensaver_album_startup seasonal_screensaver_one_day screensaver_server_unreachable) ;;
        regression-screensaver-startup) suites=(screensaver_album_startup screensaver_server_unreachable) ;;
        regression-account) suites=(people shared_access sign_in home_memories) ;;
        *) echo "::error::Unknown regression group $feature"; exit 1 ;;
    esac
    selected_dir="features/ci-selected-$feature"
    rm -rf "$selected_dir"
    mkdir -p "$selected_dir"
    for suite in "${suites[@]}"; do
        cp "features/$suite.feature" "$selected_dir/"
    done
    echo "Selected regression features: ${suites[*]}"
    feature="ci-selected-$feature"
fi
status=0
npm run test:android -- --skip-static --slots 1 --feature "$feature" || status=$?
# Emit concise scenario evidence in the workflow log, even without downloading the report ZIP.
node --input-type=module -e '
    import fs from "node:fs";
    const runs = fs.readdirSync("reports/runs").sort().reverse();
    const report = JSON.parse(fs.readFileSync("reports/runs/" + runs[0] + "/results.json", "utf8"));
    for (const s of report.scenarios) {
        console.log(s.status + ": " + s.name + (s.failedStep ? " / " + s.failedStep : ""));
        if (s.error) console.log(s.error.split("\n")[0]);
    }
' || true
grep -h "measured review playback" reports/runs/*/logs/video_review-*.log 2>/dev/null || true
# Include grouped regression and cold-switch logs, not just the standalone rotation feature.
grep -hE "LANDSCAPE ROTATION|COLD SWITCH|STARTUP TIMING" reports/runs/*/logs/*.log 2>/dev/null || true
grep -hE "STRESS RESULT|Live first-frame latency|Clip transition took" reports/runs/*/logs/playback*.log 2>/dev/null || true
grep -hE "Live first frame in|Live state=|Preloading adjacent|Using prepared|Retained previous|Selected visible|Decoded frame comparison|Direct state=|Direct video size:" reports/diagnostics/logcat-*.log 2>/dev/null || true
# The runner labels scenarios passing on retry as flaky and exits successfully.
# Preserve that evidence: a recovered device connection is allowed, an app assertion is not.
if (( status == 0 )); then
    node --input-type=module -e '
        import fs from "node:fs";
        const runs = fs.readdirSync("reports/runs").sort().reverse();
        const dir = "reports/runs/" + runs[0];
        const report = JSON.parse(fs.readFileSync(dir + "/results.json", "utf8"));
        const attempts = fs.readdirSync(dir + "/results").filter(f => f.endsWith(".json"))
            .map(f => JSON.parse(fs.readFileSync(dir + "/results/" + f, "utf8")));
        const infra = /instrumentation process is not running|device offline|device .+ not found|Could not proxy command.*socket hang up/i;
        let assertionFlake = false;
        for (const s of report.scenarios.filter(s => s.status === "flaky")) {
            const failures = attempts.filter(a => a.name === s.name && a.status === "failed");
            const recoveredInfra = failures.length > 0 && failures.every(a => infra.test(a.error || ""));
            console.log((recoveredInfra ? "Recovered infrastructure error: " : "Unresolved assertion flake: ") + s.name);
            for (const failure of failures) console.log((failure.error || "No error recorded").split("\n")[0]);
            if (!recoveredInfra) assertionFlake = true;
        }
        process.exit(assertionFlake ? 1 : 0);
    ' || status=$?
fi
adb shell dumpsys media.metrics > reports/diagnostics/decoder-metrics.txt 2>&1 || true
# A failed playback assertion can occur before the feature's final metrics step.
# Emit the decoder counts regardless of outcome; retain the full dump as an artifact.
if [[ "${E2E_STRESS_MODE:-}" =~ ^(live|paced|prepared)$ ]]; then
    python3 support/decoder_metrics.py reports/diagnostics/decoder-metrics.txt
fi
if [[ -f reports/diagnostics/live-encoder.log ]]; then
    grep "^SEGMENT " reports/diagnostics/live-encoder.log | sort -u || true
    grep '^Encoder CPU' reports/diagnostics/live-encoder.log | sort -u || true
    grep '^some avg10=' reports/diagnostics/live-encoder.log | tail -12 || true
    grep -E '^[[:space:]]*[0-9]+[[:space:]]+[0-9.]+[[:space:]]+ffmpeg' reports/diagnostics/live-encoder.log | head -10 || true
fi
if [[ "${E2E_IMMICH_CPU_SHARES:-0}" != 0 ]] &&
   ! grep -Fxq "Encoder CPU shares: $E2E_IMMICH_CPU_SHARES" reports/diagnostics/live-encoder.log; then
    echo "::error::The requested test server CPU shares were not verified"
    status=1
fi
# Do not report success on the isolated profile unless the actual Docker server
# was observed with the requested affinity and no accidental CPU time quota.
if [[ -n "${E2E_IMMICH_CPUSET:-}" ]]; then
    encoder_log=reports/diagnostics/live-encoder.log
    if ! grep -Fxq "Encoder CPU set: $E2E_IMMICH_CPUSET" "$encoder_log" ||
       ! grep -Fxq "Encoder CPU quota (NanoCPUs): 0" "$encoder_log"; then
        echo "::error::The requested encoder CPU partition was not verified"
        status=1
    fi
fi
if [[ -n "${E2E_IMMICH_CPUSET:-}" ]] &&
   ! python3 support/runner_cpu_partition.py --verify-tv; then
    echo "::error::The virtual TV lost access to its host CPUs"
    status=1
fi
if (( status != 0 )); then
    # Only retry when every failed scenario is demonstrably a test-device connection failure.
    # Preserve app assertion failures instead of masking them with a retry.
    if node --input-type=module -e '
        import fs from "node:fs";
        const runs = fs.readdirSync("reports/runs").sort().reverse();
        const report = JSON.parse(fs.readFileSync("reports/runs/" + runs[0] + "/results.json", "utf8"));
        const failed = report.scenarios.filter(s => s.status !== "passed");
        const infra = /instrumentation process is not running|device offline|device .+ not found|Could not proxy command.*socket hang up/i;
        process.exit(failed.length && failed.every(s => infra.test(s.error || "")) ? 0 : 1);
    '; then
        touch "$RUNNER_TEMP/e2e-infra-failure"
    fi
fi
exit "$status"
