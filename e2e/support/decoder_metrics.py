"""Summarise Android's decoder counters without dumping unrelated media metrics."""

import re
import sys
from pathlib import Path

FIELDS = (
    "codec", "width", "height", "frame-rate",
    "frames-rendered", "frames-dropped", "frames-skipped", "frames-released",
)


def decoder_summaries(metrics: str) -> list[str]:
    summaries = []
    for line in metrics.splitlines():
        values = dict(re.findall(r"android\.media\.mediacodec\.([\w-]+)=([^,\s)]+)", line))
        if not values.get("codec") or not {"frames-rendered", "frames-dropped"} & values.keys():
            continue
        summaries.append("DECODER " + " ".join(f"{field}={values[field]}" for field in FIELDS if field in values))
    return summaries


if __name__ == "__main__":
    for summary in decoder_summaries(Path(sys.argv[1]).read_text(errors="replace"))[-20:]:
        print(summary)
