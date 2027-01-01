"""Separate the real Immich software encoder from the virtual TV in CI."""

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


def tv_cpu_set(available: set[int], core_ids: dict[int, str]) -> str:
    return partition_cpu_sets(available, core_ids)[1]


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


def thread_ids(process: Path) -> list[int]:
    return sorted(int(task.name) for task in (process / "task").iterdir())


def pin_emulator(process: Path, cpus: set[int]) -> None:
    # Set the main thread first so any newly spawned threads inherit the mask.
    os.sched_setaffinity(int(process.name), cpus)
    for tid in thread_ids(process):
        try:
            os.sched_setaffinity(tid, cpus)
        except ProcessLookupError:
            # An existing worker can finish while enumerating /proc.
            continue
    check_emulator(process, cpus)


def check_emulator(process: Path, cpus: set[int]) -> None:
    for tid in thread_ids(process):
        try:
            actual = os.sched_getaffinity(tid)
        except ProcessLookupError:
            continue
        # Some emulator workers may deliberately restrict themselves further.
        if not actual or not actual <= cpus:
            raise RuntimeError(f"Emulator thread {tid} escaped the TV CPU partition: {actual}")
    print(f"Verified emulator PID {process.name} confined to TV CPUs {sorted(cpus)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--tv", action="store_true")
    group.add_argument("--pin-tv")
    group.add_argument("--check-tv")
    args = parser.parse_args()
    available = os.sched_getaffinity(0)
    core_ids = read_core_ids(available)
    if args.pin_tv or args.check_tv:
        cpus = {int(cpu) for cpu in (args.pin_tv or args.check_tv).split(",")}
        expected = {int(cpu) for cpu in tv_cpu_set(available, core_ids).split(",")}
        if cpus != expected:
            raise ValueError(f"Invalid TV CPU partition: {cpus}; expected {expected}")
        operation = pin_emulator if args.pin_tv else check_emulator
        operation(find_emulator(), cpus)
    else:
        print(tv_cpu_set(available, core_ids) if args.tv else encoder_cpu_set(available, core_ids))
