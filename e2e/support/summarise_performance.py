"""Summarise repeated measurements; never compare a failed or incomplete run."""
import json
import math
import os
from pathlib import Path
from statistics import median

root = Path("reports/performance")
variants = ("baseline", "tuned")

def p95(values):
    return sorted(values)[math.ceil(len(values) * 0.95) - 1]

def stats(variant, journey):
    path = root / variant / "1" / "samples.json"
    data = json.loads(path.read_text())
    assert data["build"] == variant
    samples = [s for s in data["samples"] if s["name"] == journey]
    assert len(samples) == 3
    responses = [ms for s in samples for ms in s["responseMs"]]
    assert len(responses) >= 18
    frames = sum(s["frames"]["frames"] for s in samples)
    jank = sum(s["frames"]["jankyFrames"] for s in samples)
    memory = [s["pssKb"] for s in samples if s["pssKb"] is not None]
    return {
        "responses": len(responses),
        "median_response_ms": round(median(responses), 1),
        "p95_response_ms": p95(responses),
        "frames": frames,
        "jank_pct": round(100 * jank / frames, 2),
        "median_p95_frame_ms": median(s["frames"]["p95FrameMs"] for s in samples),
        "median_p99_frame_ms": median(s["frames"]["p99FrameMs"] for s in samples),
        "median_pss_mib": round(median(memory) / 1024, 1) if memory else None,
    }

result = {journey: {variant: stats(variant, journey) for variant in variants}
          for journey in ("scroll",)}
(root / "comparison.json").write_text(json.dumps(result, indent=2) + "\n")
lines = ["## Android TV benchmark", "",
         "Same emulator, real sign-in, equivalent 48-image libraries, one warm-up and three measured rounds per journey.",
         "The verified optimised APK ran first, then the experimental thumbnail-tuned APK. Focus response includes test-automation latency; frame metrics measure UI rendering, not decoded video frames.", ""]
for journey, values in result.items():
    lines.extend(["### " + journey.capitalize(), "", "| Metric | Optimised baseline | Tuned candidate |", "|---|---:|---:|"])
    for key in values["baseline"]:
        d, o = (values[v][key] for v in variants)
        lines.append(f"| {key.replace('_', ' ')} | {d} | {o} |")
    lines.append("")
summary = "\n".join(lines) + "\n"
print(summary)
if os.environ.get("GITHUB_STEP_SUMMARY"):
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
        f.write(summary)
