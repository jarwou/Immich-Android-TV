"""Separate the real Immich software encoder from the virtual TV in CI."""

import argparse
import os
from pathlib import Path


def encoder_cpu_set(available: set[int]) -> str:
    """Keep at least two runner CPUs outside the server's allowed affinity."""
    if len(available) < 4:
        raise ValueError("CPU-partitioned live playback requires four available runner CPUs")
    return ",".join(map(str, sorted(available)[-2:]))


def tv_cpu_set(available: set[int]) -> str:
    encoder = {int(cpu) for cpu in encoder_cpu_set(available).split(",")}
    return ",".join(map(str, sorted(available - encoder)))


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
    if args.pin_tv or args.check_tv:
        cpus = {int(cpu) for cpu in (args.pin_tv or args.check_tv).split(",")}
        expected = {int(cpu) for cpu in tv_cpu_set(available).split(",")}
        if cpus != expected:
            raise ValueError(f"Invalid TV CPU partition: {cpus}; expected {expected}")
        operation = pin_emulator if args.pin_tv else check_emulator
        operation(find_emulator(), cpus)
    else:
        print(tv_cpu_set(available) if args.tv else encoder_cpu_set(available))
