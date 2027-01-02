"""Select the existing playback E2E scopes, with one emulator at a time."""

import json
import os

FULL_MATRIX = json.loads(r'''
[
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"slideshow_direction","segment_interval":0},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"controls_auto_hide","segment_interval":0},
  {"mode":"paced","codec":"h264","resolution":1080,"feature":"playback_slideshow_preload","segment_interval":1000},
  {"mode":"paced","codec":"hevc","resolution":1080,"feature":"playback_slideshow_preload","segment_interval":1000},
  {"mode":"live","codec":"h264","resolution":480,"feature":"playback_stress","segment_interval":0,"label":"encoder-isolated","isolate_encoder":true},
  {"mode":"live","codec":"h264","resolution":720,"feature":"playback_stress","segment_interval":0,"label":"encoder-isolated","isolate_encoder":true},
  {"mode":"live","codec":"h264","resolution":1080,"feature":"playback_stress","segment_interval":0,"label":"encoder-isolated","isolate_encoder":true},
  {"mode":"paced","codec":"h264","resolution":720,"feature":"playback_cached_stress","segment_interval":1000},
  {"mode":"paced","codec":"h264","resolution":1080,"feature":"playback_cached_stress","segment_interval":1000},
  {"mode":"paced","codec":"hevc","resolution":1080,"feature":"playback_cached_stress","segment_interval":1000},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"regression-review","segment_interval":0},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"regression-navigation","segment_interval":0},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"regression-albums","segment_interval":0},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"regression-browse","segment_interval":0},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"regression-overlays","segment_interval":0},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"regression-slideshow","segment_interval":0},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"regression-account","segment_interval":0},
  {"mode":"prepared","codec":"h264","resolution":1080,"feature":"playback_prepared_stress","segment_interval":0},
  {"mode":"prepared","codec":"hevc","resolution":1080,"feature":"playback_prepared_stress","segment_interval":0},
  {"mode":"live","codec":"h264","resolution":1080,"feature":"playback_stress","segment_interval":0,"label":"encoder-cpu-1_5","cpu_limit":"1.5"},
  {"mode":"paced","codec":"h264","resolution":1080,"feature":"playback_cached_stress","segment_interval":1800,"label":"slower-segments"},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"performance","segment_interval":0,"run_slow":"1"},
  {"mode":"candidate","codec":"h264","resolution":1080,"feature":"large_album_library","segment_interval":0,"run_slow":"1"}
]
''')


def select_matrix(environ):
    matrix = [dict(job) for job in FULL_MATRIX]
    preload = environ.get("PRELOAD_ONLY") == "true"
    compare = environ.get("ENCODER_COMPARE") == "true"
    isolation = environ.get("LIVE_ISOLATION_CHECK") == "true"
    ci_repair = environ.get("CI_REPAIR") == "true"
    live_resource = environ.get("LIVE_RESOURCE_CHECK") == "true"
    smoke = environ.get("V9_SMOKE") == "true"
    repair = environ.get("V9_REPAIR") == "true"
    final_check = environ.get("V9_FINAL_CHECK") == "true"
    screensaver = environ.get("V9_SCREENSAVER") == "true"
    scrub = environ.get("SCRUB_CHECK") == "true"
    scrub_videos = environ.get("SCRUB_VIDEOS_CHECK") == "true"
    portrait = environ.get("PORTRAIT_CHECK") == "true"
    landscape = environ.get("LANDSCAPE_CHECK") == "true"
    quality = environ.get("VIDEO_QUALITY_CHECK") == "true"
    legacy_live = environ.get("LEGACY_LIVE_CHECK") == "true"
    landscape_cold = environ.get("LANDSCAPE_COLD_CHECK") == "true"
    landscape_direct = environ.get("LANDSCAPE_DIRECT_CHECK") == "true"
    scrub_full = environ.get("SCRUB_FULL") == "true"
    encoder_baseline = environ.get("ENCODER_BASELINE") == "true"
    recorded_live_60 = environ.get("RECORDED_LIVE_60") == "true"
    gpu_backend_check = environ.get("GPU_BACKEND_CHECK") == "true"
    assert sum((preload, compare, isolation, ci_repair, live_resource, smoke, repair, final_check, screensaver, scrub, scrub_videos, scrub_full, portrait, landscape, landscape_cold, landscape_direct, quality, legacy_live, encoder_baseline, recorded_live_60, gpu_backend_check)) <= 1, "Choose one diagnostic scope"
    # APK reuse is guarded by the actual build-input diff and checksum after checkout.
    if scrub_full:
        live480 = next(job for job in matrix if job["mode"] == "live" and job["resolution"] == 480)
        paced = next(job for job in matrix if job["mode"] == "paced" and job["feature"] == "playback_cached_stress"
                     and job["codec"] == "h264" and job["resolution"] == 1080 and job["segment_interval"] == 1000)
        live1080 = next(job for job in matrix if job["mode"] == "live" and job["resolution"] == 1080
                        and job.get("isolate_encoder"))
        matrix.extend([
            dict(live480, label="encoder-cpu-1_5", cpu_limit="1.5", isolate_encoder=False),
            dict(paced, resolution=480, label="paced-480"),
            dict(paced, codec="hevc", label="4k60-hevc-source", hevc_60="1"),
            dict(live1080, label="encoder-isolated-4k60-both-sources", hevc_60="1"),
        ])
    elif legacy_live:
        review = next(job for job in matrix if job["feature"] == "regression-review")
        matrix = [dict(review, feature="regression-legacy-live", label="legacy-live-rendered-frame")]
    elif quality:
        review = next(job for job in matrix if job["feature"] == "regression-review")
        matrix = [dict(review, feature="landscape_quality", label="video-quality")]
    elif landscape or landscape_direct or landscape_cold:
        review = next(job for job in matrix if job["feature"] == "regression-review")
        feature = "landscape_direct" if landscape_direct else "landscape_rotation_cold" if landscape_cold else "landscape_rotation"
        matrix = [dict(review, feature=feature, label=feature.replace("_", "-") + "-diagnostic")]
        if landscape:
            matrix.append(dict(review, feature="settings_navigation", label="build-identity"))
    elif portrait:
        review = next(job for job in matrix if job["feature"] == "regression-review")
        matrix = [dict(review, feature="regression-portrait", label="portrait-rotation")]
    elif scrub or scrub_videos:
        review = next(job for job in matrix if job["feature"] == "regression-review")
        matrix = [dict(
            review,
            feature="regression-scrub-videos" if scrub_videos else "video_review",
            label="scrubbing-and-videos" if scrub_videos else "precision-scrubbing",
        )]
    elif screensaver:
        slideshow = next(job for job in matrix if job["feature"] == "regression-slideshow")
        matrix = [dict(slideshow, feature="regression-screensaver-startup")]
    elif final_check:
        pending = {"regression-slideshow", "regression-account"}
        live480 = next(job for job in matrix if job["mode"] == "live" and job["resolution"] == 480)
        paced = next(job for job in matrix if job["mode"] == "paced" and job["feature"] == "playback_cached_stress"
                     and job["codec"] == "h264" and job["resolution"] == 1080 and job["segment_interval"] == 1000)
        matrix = [job for job in matrix if job["feature"] in pending]
        matrix.extend([
            dict(live480, label="encoder-cpu-1_5", cpu_limit="1.5", isolate_encoder=False),
            dict(paced, resolution=480, label="paced-480"),
            dict(paced, codec="hevc", label="4k60-hevc-source", hevc_60="1"),
        ])
    elif repair:
        failed_features = {"regression-navigation", "regression-browse", "regression-account",
                           "regression-slideshow", "performance", "large_album_library"}
        matrix = [job for job in matrix if job["feature"] in failed_features
                  or (job["mode"] == "live" and job["resolution"] == 480)]
        live480 = next(job for job in matrix if job["mode"] == "live")
        matrix.append(dict(live480, label="encoder-cpu-1_5", cpu_limit="1.5", isolate_encoder=False))
    elif smoke:
        matrix = [
            job for job in matrix
            if job["resolution"] == 1080 and (
                job["feature"] == "playback_slideshow_preload"
                or (job["feature"] == "playback_stress" and job.get("isolate_encoder"))
                or job["feature"] == "regression-review"
            )
        ]
    elif preload:
        matrix = [job for job in matrix if job["feature"] == "playback_slideshow_preload"]
    elif live_resource:
        live480 = next(job for job in matrix if job["mode"] == "live" and job["resolution"] == 480)
        paced480 = next(job for job in matrix if job["mode"] == "paced" and job["feature"] == "playback_cached_stress"
                        and job["codec"] == "h264" and job["resolution"] == 1080 and job["segment_interval"] == 1000)
        matrix = [job for job in matrix if job["mode"] == "live" and job.get("isolate_encoder")]
        matrix.extend([
            dict(live480, label="encoder-cpu-1_5", cpu_limit="1.5", isolate_encoder=False),
            dict(paced480, resolution=480, label="paced-480"),
        ])
    elif ci_repair:
        live480 = next(job for job in matrix if job["mode"] == "live" and job["resolution"] == 480)
        matrix = [job for job in matrix if job == live480
                  or (job["mode"] == "prepared" and job["codec"] == "h264")
                  or job["feature"] in {"performance", "large_album_library"}]
        matrix.append(dict(live480, label="encoder-cpu-1_5", cpu_limit="1.5", isolate_encoder=False))
    elif recorded_live_60:
        # Both source clips really run at 60 fps, with the same 1080p H264 quality.
        # The first case replays exact bytes and HTTP timing captured on another runner;
        # the second remains a real concurrent live session with no hard TV CPU pinning.
        paced = next(job for job in matrix if job["mode"] == "paced" and job["feature"] == "playback_cached_stress"
                     and job["codec"] == "h264" and job["resolution"] == 1080 and job["segment_interval"] == 1000)
        live = next(job for job in matrix if job["mode"] == "live" and job["resolution"] == 1080 and job.get("isolate_encoder"))
        matrix = [
            dict(paced, label="recorded-server-4k60", hevc_60="1", recorded_hls=True, segment_interval=0),
            dict(live, label="balanced-real-4k60", hevc_60="1", cpu_shares="1024", tv_cores=2),
        ]
    elif gpu_backend_check:
        # Run 53127991151 selected Lavapipe for Vulkan but ANGLE/SwiftShader
        # for GLES (guest Vulkan is disabled). Explicitly select the verified
        # alternative GLES path, not the original direct SwiftShader renderer.
        # Source, CPU topology, quality, recorded timing and assertions stay fixed.
        paced = next(job for job in matrix if job["mode"] == "paced" and job["feature"] == "playback_cached_stress"
                     and job["codec"] == "h264" and job["resolution"] == 1080 and job["segment_interval"] == 1000)
        live = next(job for job in matrix if job["mode"] == "live" and job["resolution"] == 1080 and job.get("isolate_encoder"))
        matrix = [
            dict(paced, label="swangle-recorded-4k60", hevc_60="1", recorded_hls=True,
                 recorded_run_id="53124261069", segment_interval=0, gpu="swangle"),
            dict(live, label="swangle-real-4k60", hevc_60="1", cpu_shares="1024", tv_cores=2, gpu="swangle"),
        ]
    elif encoder_baseline:
        # Match the 1080p H264 live profile with real Immich-produced HLS bytes,
        # but no simultaneous software encoder while the TV plays.
        paced = next(job for job in matrix if job["mode"] == "paced" and job["feature"] == "playback_cached_stress"
                     and job["codec"] == "h264" and job["resolution"] == 1080 and job["segment_interval"] == 1000)
        matrix = [dict(paced, label="producer-baseline-control")]
    elif isolation:
        matrix = [job for job in matrix if job.get("isolate_encoder")]
    elif compare:
        # Deliberate same-host contention experiment, not the split NAS/TV topology.
        # These assertions still fail the diagnostic run if shared CPU causes stalls.
        live = next(job for job in matrix if job["mode"] == "live" and job["resolution"] == 1080)
        matrix = [
            dict(live, label="uncapped-shared-host", cpu_limit="0", isolate_encoder=False),
            dict(live, label="encoder-cpu-1_5", cpu_limit="1.5", isolate_encoder=False),
            live,
        ]
    assert matrix, "No test jobs selected"
    return matrix


def main():
    matrix = select_matrix(os.environ)
    print(f"Selected {len(matrix)} E2E jobs")
    with open(os.environ["GITHUB_OUTPUT"], "a") as output:
        output.write("matrix=" + json.dumps(matrix, separators=(",", ":")) + "\n")
        output.write("max_parallel=1\n")  # A single emulator stream, including full regressions.


if __name__ == "__main__":
    main()
