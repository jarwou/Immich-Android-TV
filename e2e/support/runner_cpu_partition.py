"""Reserve two host logical CPUs for the real Immich software encoder in CI."""

import os


def encoder_cpu_set(available: set[int]) -> str:
    """Keep at least two runner CPUs outside the server's allowed affinity."""
    if len(available) < 4:
        raise ValueError("CPU-partitioned live playback requires four available runner CPUs")
    return ",".join(map(str, sorted(available)[-2:]))


if __name__ == "__main__":
    print(encoder_cpu_set(os.sched_getaffinity(0)))
