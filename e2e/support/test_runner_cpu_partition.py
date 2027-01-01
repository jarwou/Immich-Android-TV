import tempfile
import unittest
from pathlib import Path
from unittest.mock import call, patch

from runner_cpu_partition import (
    check_emulator,
    encoder_cpu_set,
    find_emulator,
    pin_emulator,
    read_core_ids,
    tv_cpu_set,
)


class RunnerCpuPartitionTest(unittest.TestCase):
    def test_reserves_two_cpus_for_encoder_and_two_for_virtual_tv(self):
        cores = {cpu: str(cpu) for cpu in range(4)}
        self.assertEqual(encoder_cpu_set(set(cores), cores), "2,3")
        self.assertEqual(tv_cpu_set(set(cores), cores), "0,1")

    def test_uses_available_affinity_not_assumed_cpu_numbers(self):
        cores = {cpu: str(cpu) for cpu in (2, 4, 8, 10)}
        self.assertEqual(encoder_cpu_set(set(cores), cores), "8,10")
        self.assertEqual(tv_cpu_set(set(cores), cores), "2,4")

    def test_does_not_assign_more_encoder_cpus_on_larger_runner(self):
        cores = {cpu: str(cpu) for cpu in range(8)}
        self.assertEqual(encoder_cpu_set(set(cores), cores), "6,7")
        self.assertEqual(tv_cpu_set(set(cores), cores), "0,1,2,3,4,5")

    def test_refuses_runner_without_capacity_for_both_devices(self):
        cores = {cpu: str(cpu) for cpu in range(3)}
        with self.assertRaisesRegex(ValueError, "four available"):
            encoder_cpu_set(set(cores), cores)

    def test_contiguous_siblings_do_not_strand_either_device_on_one_core(self):
        # Observed on the failed 1080p GitHub runner.
        cores = {0: "0-1", 1: "0-1", 2: "2-3", 3: "2-3"}
        self.assertEqual(encoder_cpu_set(set(cores), cores), "1,3")
        self.assertEqual(tv_cpu_set(set(cores), cores), "0,2")

    def test_interleaved_siblings_remain_balanced(self):
        # Observed on the passing 720p GitHub runner.
        cores = {0: "0,2", 1: "1,3", 2: "0,2", 3: "1,3"}
        self.assertEqual(encoder_cpu_set(set(cores), cores), "2,3")
        self.assertEqual(tv_cpu_set(set(cores), cores), "0,1")

    def test_prefers_no_physical_core_overlap_where_possible(self):
        cores = {0: "0", 1: "1", 2: "2", 3: "3", 4: "4-5", 5: "4-5"}
        encoder = {int(cpu) for cpu in encoder_cpu_set(set(cores), cores).split(",")}
        tv = set(cores) - encoder
        self.assertEqual(len({cores[cpu] for cpu in encoder}), 2)
        self.assertGreaterEqual(len({cores[cpu] for cpu in tv}), 2)
        self.assertFalse({cores[cpu] for cpu in encoder} & {cores[cpu] for cpu in tv})

    def test_reads_sibling_masks_for_non_contiguous_allowed_cpus(self):
        with tempfile.TemporaryDirectory() as directory:
            sysfs = Path(directory)
            for cpu, mask in {2: "2,8", 4: "4,10", 8: "2,8", 10: "4,10"}.items():
                topology = sysfs / f"cpu{cpu}" / "topology"
                topology.mkdir(parents=True)
                (topology / "thread_siblings_list").write_text(mask + "\n")
            cores = read_core_ids({2, 4, 8, 10}, sysfs)
            self.assertEqual(encoder_cpu_set(set(cores), cores), "8,10")
            self.assertEqual(tv_cpu_set(set(cores), cores), "2,4")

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
