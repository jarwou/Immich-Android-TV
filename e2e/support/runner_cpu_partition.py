"""Reserve encoder capacity without restricting the virtual TV in CI."""

import argparse
import os
from itertools import combinations
from pathlib import Path


def read_core_ids(available: set[int], sysfs: Path = Path("/sys/devices/system/cpu")) -> dict[int, str]:
    """Use Linux's sibling masks, not CPU numbering, to identify physical cores."""
    return {
        cpu: (sysfs / f"cpu{cpu}" / "topology" / "thread_siblings_list").read_text().strip()
        for cpu in available
    }


def partition_cpu_sets(available: set[int], core_ids: dict[int, str]) -> tuple[str, str]:
    """Reserve two encoder threads while maximising both devices' physical core access.

    On four distinct cores the devices can use separate cores. On a two-core,
    four-thread runner, give each device one sibling of each physical core.
    Splitting contiguous logical IDs can instead strand the decoder on one core.
    """
    if len(available) < 4:
        raise ValueError("CPU-partitioned live playback requires four available runner CPUs")

    def score(pair: tuple[int, int]) -> tuple[int, int, int, tuple[int, int]]:
        encoder_cores = {core_ids[cpu] for cpu in pair}
        tv_cores = {core_ids[cpu] for cpu in available - set(pair)}
        return min(2, len(tv_cores)), len(encoder_cores), -len(tv_cores & encoder_cores), pair

    encoder = set(max(combinations(sorted(available), 2), key=score))
    return ",".join(map(str, sorted(encoder))), ",".join(map(str, sorted(available - encoder)))


def encoder_cpu_set(available: set[int], core_ids: dict[int, str]) -> str:
    return partition_cpu_sets(available, core_ids)[0]



def find_emulator(proc: Path = Path("/proc")) -> Path:
    """Select only the single QEMU process launched by this isolated CI job."""
    matches = []
    for entry in proc.iterdir():
        if not entry.name.isdecimal():
            continue
        try:
            executable = (entry / "exe").readlink().name
        except (FileNotFoundError, PermissionError, ProcessLookupError):
            continue
        if executable.startswith("qemu-system-"):
            matches.append(entry)
    if len(matches) != 1:
        raise RuntimeError(f"Expected exactly one QEMU emulator, found {len(matches)}")
    return matches[0]


def verify_emulator_capacity(process: Path, available: set[int]) -> None:
    """QEMU must retain the full host CPU allowance, not the encoder's smaller set."""
    if len(available) < 4:
        raise ValueError("Live playback requires four available runner CPUs")
    actual = os.sched_getaffinity(int(process.name))
    if not available <= actual:
        raise RuntimeError(f"Emulator cannot use all runner CPUs: {actual}; expected {available}")
    print(f"Verified emulator PID {process.name} can use runner CPUs {sorted(available)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--verify-tv", action="store_true")
    args = parser.parse_args()
    available = os.sched_getaffinity(0)
    if args.verify_tv:
        verify_emulator_capacity(find_emulator(), available)
    else:
        print(encoder_cpu_set(available, read_core_ids(available)))
