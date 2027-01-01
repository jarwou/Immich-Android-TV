import tempfile
import unittest
from pathlib import Path
from unittest.mock import call, patch

from runner_cpu_partition import (
    check_emulator,
    encoder_cpu_set,
    find_emulator,
    pin_emulator,
    tv_cpu_set,
)


class RunnerCpuPartitionTest(unittest.TestCase):
    def test_reserves_two_cpus_for_encoder_and_two_for_virtual_tv(self):
        self.assertEqual(encoder_cpu_set({0, 1, 2, 3}), "2,3")
        self.assertEqual(tv_cpu_set({0, 1, 2, 3}), "0,1")

    def test_uses_available_affinity_not_assumed_cpu_numbers(self):
        self.assertEqual(encoder_cpu_set({2, 4, 8, 10}), "8,10")
        self.assertEqual(tv_cpu_set({2, 4, 8, 10}), "2,4")

    def test_does_not_assign_more_encoder_cpus_on_larger_runner(self):
        self.assertEqual(encoder_cpu_set(set(range(8))), "6,7")
        self.assertEqual(tv_cpu_set(set(range(8))), "0,1,2,3,4,5")

    def test_refuses_runner_without_capacity_for_both_devices(self):
        with self.assertRaisesRegex(ValueError, "four available"):
            encoder_cpu_set({0, 1, 2})

    def test_refuses_to_pin_an_ambiguous_emulator(self):
        with tempfile.TemporaryDirectory() as directory:
            proc = Path(directory)
            for pid, exe in [(123, "qemu-system-x86_64"), (456, "bash")]:
                entry = proc / str(pid)
                entry.mkdir()
                (entry / "exe").symlink_to(f"/bin/{exe}")
            self.assertEqual(find_emulator(proc).name, "123")
            extra = proc / "789"
            extra.mkdir()
            (extra / "exe").symlink_to("/bin/qemu-system-x86_64-headless")
            with self.assertRaisesRegex(RuntimeError, "exactly one"):
                find_emulator(proc)

    @patch("runner_cpu_partition.os.sched_getaffinity", return_value={0, 1})
    @patch("runner_cpu_partition.os.sched_setaffinity")
    @patch("runner_cpu_partition.thread_ids", return_value=[123, 124, 125])
    def test_pins_main_thread_then_all_existing_workers(self, _threads, set_mask, _get):
        pin_emulator(Path("/proc/123"), {0, 1})
        self.assertEqual(set_mask.call_args_list, [
            call(123, {0, 1}), call(123, {0, 1}), call(124, {0, 1}), call(125, {0, 1}),
        ])

    @patch("runner_cpu_partition.os.sched_getaffinity", side_effect=[{0}, {0, 2}])
    @patch("runner_cpu_partition.thread_ids", return_value=[123, 124])
    def test_detects_emulator_worker_sharing_encoder_core(self, _threads, _get):
        with self.assertRaisesRegex(RuntimeError, "escaped"):
            check_emulator(Path("/proc/123"), {0, 1})


if __name__ == "__main__":
    unittest.main()
