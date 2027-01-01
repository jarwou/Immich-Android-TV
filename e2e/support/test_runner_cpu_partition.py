import unittest

from runner_cpu_partition import encoder_cpu_set


class RunnerCpuPartitionTest(unittest.TestCase):
    def test_reserves_two_cpus_for_encoder_and_two_for_virtual_tv(self):
        self.assertEqual(encoder_cpu_set({0, 1, 2, 3}), "2,3")

    def test_uses_available_affinity_not_assumed_cpu_numbers(self):
        self.assertEqual(encoder_cpu_set({2, 4, 8, 10}), "8,10")

    def test_does_not_assign_more_encoder_cpus_on_larger_runner(self):
        self.assertEqual(encoder_cpu_set(set(range(8))), "6,7")

    def test_refuses_runner_without_capacity_for_both_devices(self):
        with self.assertRaisesRegex(ValueError, "four available"):
            encoder_cpu_set({0, 1, 2})


if __name__ == "__main__":
    unittest.main()
