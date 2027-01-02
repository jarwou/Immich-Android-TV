"""Measure the pinned Immich software HLS encoder without an Android emulator.

This is a producer-capacity diagnostic, not an app acceptance test. The profile
matches the live stress fixtures and observed Immich ffmpeg command; it does
not model API/session overhead or hardware QSV performance.
"""
import argparse
import json
import os
from pathlib import Path
import statistics
import subprocess
import tempfile
import time
from fractions import Fraction

CLIPS = (
    ("avc-4k60", 30, "60000/1001", "libx264", 120),
    ("hevc-4k30", 36, "30000/1001", "libx265", 60),
)


def run(args, *, timeout=300, capture=False):
    return subprocess.run(args, check=True, timeout=timeout, text=True,
                          stdout=subprocess.PIPE if capture else None).stdout


def video_stream(path):
    return json.loads(run([
        "ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries",
        "stream=codec_name,width,height,avg_frame_rate,r_frame_rate", "-of", "json", str(path)
    ], capture=True))["streams"][0]


def generate_fixture(path, duration, rate, encoder):
    extra = (["-x265-params", "pools=2:frame-threads=2:log-level=error", "-tag:v", "hvc1"]
             if encoder == "libx265" else [])
    run([
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
        "-f", "lavfi", "-i", f"testsrc2=size=1280x720:rate={rate}:duration={duration}",
        "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo",
        "-vf", "scale=3840:2160:flags=fast_bilinear,setsar=1",
        "-c:v", encoder, "-preset", "ultrafast", "-threads", "4", *extra,
        "-b:v", "14M", "-maxrate", "18M", "-bufsize", "36M",
        "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest",
        "-movflags", "+faststart", str(path)
    ])


def encoder_args(name, output, fps, gop):
    return [
        "-nostdin", "-nostats", "-hide_banner", "-loglevel", "error",
        "-i", f"{name}.mp4", "-c:v", "libx264", "-c:a", "aac",
        "-map", "0:0", "-map_metadata", "-1", "-map", "0:1", "-ac", "2",
        "-g", str(gop), "-keyint_min", str(gop), "-preset", "ultrafast",
        "-crf", "23", "-maxrate", "8000k", "-bufsize", "16000k",
        "-threads", "2", "-sc_threshold:v", "0", "-copyts", "-r", fps,
        "-avoid_negative_ts", "disabled", "-f", "hls", "-hls_time", "2",
        "-hls_list_size", "0", "-hls_segment_type", "fmp4",
        "-hls_fmp4_init_filename", "init.mp4", "-hls_segment_options", "movflags=+frag_discont",
        "-hls_flags", "temp_file", "-hls_segment_filename", f"{output}/seg_%d.m4s",
        "-start_number", "0", "-vf", "scale=-2:1080", f"{output}/playlist.m3u8"
    ]


def segment_timing(playlist, started_wall, elapsed):
    """Use committed segment mtimes; require a complete, non-empty finite stream."""
    lines = playlist.read_text().splitlines()
    if not lines or lines[0] != "#EXTM3U" or "#EXT-X-ENDLIST" not in lines:
        raise ValueError("Expected a complete finite HLS playlist")
    segments = []
    duration = None
    for line in lines:
        if line.startswith("#EXTINF:"):
            duration = float(line.split(":", 1)[1].split(",")[0])
        elif line.startswith("seg_") and line.endswith(".m4s"):
            expected = f"seg_{len(segments)}.m4s"
            if line != expected or duration is None or duration <= 0:
                raise ValueError(f"Invalid segment sequence or duration: {line}")
            stat = (playlist.parent / line).stat()
            if stat.st_size == 0:
                raise ValueError(f"Empty segment: {line}")
            segments.append((duration, stat.st_mtime, stat.st_size))
            duration = None
    if len(segments) < 2 or (playlist.parent / "init.mp4").stat().st_size == 0:
        raise ValueError("Insufficient HLS output")
    deltas = [b[1] - a[1] for a, b in zip(segments, segments[1:])]
    if any(delta <= 0 for delta in deltas):
        raise ValueError("Segment timestamps did not advance")
    media_seconds = sum(segment[0] for segment in segments)
    return {
        "segments": len(segments),
        "media_seconds": round(media_seconds, 3),
        "process_seconds": round(elapsed, 3),
        "overall_media_rate": round(media_seconds / elapsed, 3),
        "first_segment_seconds": round(segments[0][1] - started_wall, 3),
        "steady_media_rate": round(sum(s[0] for s in segments[1:]) / sum(deltas), 3),
        "median_segment_seconds": round(statistics.median(deltas), 3),
        "maximum_segment_seconds": round(max(deltas), 3),
        "segment_seconds": [round(delta, 3) for delta in deltas],
        "segment_bytes": [s[2] for s in segments],
    }


def benchmark(directory, image, clip, profile, cpuset):
    name, duration, rate, _, gop = clip
    output = f"{name}-{profile}"
    (directory / output).mkdir()
    source = video_stream(directory / f"{name}.mp4")
    if (source["width"], source["height"]) != (3840, 2160):
        raise ValueError(f"Wrong source dimensions: {source}")
    fps = source["avg_frame_rate"]
    if abs(float(Fraction(fps)) - float(Fraction(rate))) > 0.1:
        raise ValueError(f"Wrong source frame rate: {source}")
    args = [
        "docker", "run", "--rm", "--network", "none", "--cpu-shares", "256",
        "--user", f"{os.getuid()}:{os.getgid()}",
        "--mount", f"type=bind,source={directory},target=/work", "--workdir", "/work",
        "--entrypoint", "ffmpeg",
    ]
    if cpuset:
        args.extend(["--cpuset-cpus", cpuset])
    args.extend([image, *encoder_args(name, output, fps, gop)])
    started_wall = time.time()
    start = time.monotonic()
    run(args)
    elapsed = time.monotonic() - start
    playlist = directory / output / "playlist.m3u8"
    result = segment_timing(playlist, started_wall, elapsed)
    video = video_stream(playlist)
    if (video["codec_name"], video["width"], video["height"]) != ("h264", 1920, 1080):
        raise ValueError(f"Wrong output codec or dimensions: {video}")
    if not any(
        value and value != "0/0" and abs(float(Fraction(value)) - float(Fraction(rate))) <= 0.1
        for value in (video.get("avg_frame_rate"), video.get("r_frame_rate"))
    ):
        raise ValueError(f"Wrong output frame rate: {video}")
    if abs(result["media_seconds"] - duration) > 0.2:
        raise ValueError(f"Incomplete encoded duration: {result}")
    return {"clip": name, "profile": profile, "cpuset": cpuset or "all",
            "source": source, "output": video, **result}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--image", required=True)
    parser.add_argument("--cpuset", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    report = {"image": args.image,
              "image_id": run(["docker", "image", "inspect", "--format", "{{.Id}}",
                               args.image], capture=True).strip(),
              "measurements": []}
    with tempfile.TemporaryDirectory(prefix="immich-encoder-baseline-") as temp:
        directory = Path(temp)
        for clip in CLIPS:
            name, duration, rate, encoder, _ = clip
            generate_fixture(directory / f"{name}.mp4", duration, rate, encoder)
            for profile, cpuset in (("isolated", args.cpuset), ("all-host-cpus", None)):
                result = benchmark(directory, args.image, clip, profile, cpuset)
                report["measurements"].append(result)
                args.output.write_text(json.dumps(report, indent=2) + "\n")
                print("ENCODER BASELINE " + json.dumps(result), flush=True)
    # A rate below real time is a diagnostic finding, not an app test pass/fail.
    # The separate paced app test retains all of its original acceptance assertions.
    print("Producer measurements are diagnostic; live playback acceptance remains required.")


if __name__ == "__main__":
    main()
