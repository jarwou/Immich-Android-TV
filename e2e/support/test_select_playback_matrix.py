import json
import os
import re
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from select_playback_matrix import main, select_matrix


class PlaybackMatrixTests(unittest.TestCase):
    def test_graphics_comparison_preserves_real_live_and_recorded_4k60_inputs(self):
        recorded, live = select_matrix({"GPU_BACKEND_CHECK": "true"})
        self.assertEqual(recorded["mode"], "paced")
        self.assertEqual(recorded["recorded_run_id"], "53124261069")
        self.assertTrue(recorded["recorded_hls"])
        self.assertEqual(recorded["segment_interval"], 0)
        self.assertEqual(live["mode"], "live")
        self.assertEqual(live["feature"], "playback_stress")
        self.assertNotIn("recorded_hls", live)
        self.assertTrue(live["isolate_encoder"])
        self.assertEqual(live["cpu_shares"], "1024")
        self.assertEqual(live["tv_cores"], 2)
        for job in (recorded, live):
            self.assertEqual(job["resolution"], 1080)
            self.assertEqual(job["hevc_60"], "1")
            self.assertEqual(job["codec"], "h264")
            self.assertEqual(job["gpu"], "swangle")

    def test_landscape_diagnostic_also_checks_build_identity_serially(self):
        matrix = select_matrix({"LANDSCAPE_CHECK": "true"})
        self.assertEqual(len(matrix), 2)
        self.assertEqual(matrix[1]["feature"], "settings_navigation")
        self.assertEqual(matrix[0]["mode"], "candidate")
        self.assertEqual(matrix[0]["feature"], "landscape_rotation")
        self.assertEqual(matrix[0]["resolution"], 1080)

    def test_video_quality_scope_uses_one_candidate(self):
        matrix = select_matrix({"VIDEO_QUALITY_CHECK": "true"})
        self.assertEqual(len(matrix), 1)
        self.assertEqual(matrix[0]["feature"], "landscape_quality")
        self.assertEqual(matrix[0]["resolution"], 1080)
        with self.assertRaisesRegex(AssertionError, "Choose one diagnostic scope"):
            select_matrix({"VIDEO_QUALITY_CHECK": "true", "LANDSCAPE_CHECK": "true"})

    def test_legacy_live_uses_one_candidate(self):
        matrix = select_matrix({"LEGACY_LIVE_CHECK": "true"})
        self.assertEqual(len(matrix), 1)
        self.assertEqual(matrix[0]["mode"], "candidate")
        self.assertEqual(matrix[0]["feature"], "regression-legacy-live")
        self.assertEqual(matrix[0]["resolution"], 1080)
        with self.assertRaisesRegex(AssertionError, "Choose one diagnostic scope"):
            select_matrix({"LEGACY_LIVE_CHECK": "true", "SCRUB_FULL": "true"})

    def test_cold_switch_diagnostic_uses_one_candidate(self):
        matrix = select_matrix({"LANDSCAPE_COLD_CHECK": "true"})
        self.assertEqual(len(matrix), 1)
        self.assertEqual(matrix[0]["feature"], "landscape_rotation_cold")
        self.assertEqual(matrix[0]["resolution"], 1080)
        with self.assertRaisesRegex(AssertionError, "Choose one diagnostic scope"):
            select_matrix({"LANDSCAPE_COLD_CHECK": "true", "LANDSCAPE_CHECK": "true"})

    def test_direct_landscape_diagnostic_uses_one_candidate(self):
        matrix = select_matrix({"LANDSCAPE_DIRECT_CHECK": "true"})
        self.assertEqual(len(matrix), 1)
        self.assertEqual(matrix[0]["feature"], "landscape_direct")
        self.assertEqual(matrix[0]["mode"], "candidate")
        with self.assertRaisesRegex(AssertionError, "Choose one diagnostic scope"):
            select_matrix({"LANDSCAPE_DIRECT_CHECK": "true", "LANDSCAPE_CHECK": "true"})

    def test_full_regressions_keep_raw_live_and_all_existing_scopes(self):
        matrix = select_matrix({"SCRUB_FULL": "true"})
        self.assertEqual(len(matrix), 27)
        raw = {job["resolution"] for job in matrix if job["mode"] == "live" and job.get("isolate_encoder")}
        self.assertEqual(raw, {480, 720, 1080})
        both_60 = [job for job in matrix if job['mode'] == 'live' and job.get('hevc_60') == '1']
        self.assertEqual(len(both_60), 1)
        self.assertEqual(both_60[0]['resolution'], 1080)
        self.assertTrue(both_60[0]['isolate_encoder'])
        self.assertTrue(any(job["feature"] == "large_album_library" for job in matrix))
        self.assertTrue(any(job["feature"] == "performance" for job in matrix))

    def test_full_regression_runs_every_feature_including_slow_suites(self):
        e2e = Path(__file__).resolve().parents[1]
        groups = {
            name: set(features.split())
            for name, features in re.findall(
                r"^\s+(regression-[\w-]+)\) suites=\(([^)]+)\) ;;",
                (e2e / "run-live-video-ci.sh").read_text(),
                re.MULTILINE,
            )
        }
        expected = {file.stem for file in (e2e / "features").glob("*.feature")}
        covered = set()
        slow_covered = set()
        for job in select_matrix({"SCRUB_FULL": "true"}):
            features = groups.get(job["feature"], {job["feature"]})
            covered.update(features)
            if job.get("run_slow") == "1":
                slow_covered.update(features)
        self.assertEqual(covered, expected)
        slow = {
            file.stem for file in (e2e / "features").glob("*.feature")
            if re.search(r"^\s*@slow\b", file.read_text(), re.MULTILINE)
        }
        self.assertLessEqual(slow, slow_covered)

    def test_every_scope_emits_one_serial_emulator_stream(self):
        for scope in (None, "GPU_BACKEND_CHECK", "SCRUB_FULL", "RECORDED_LIVE_60", "LANDSCAPE_CHECK", "LANDSCAPE_DIRECT_CHECK", "LANDSCAPE_COLD_CHECK", "VIDEO_QUALITY_CHECK", "LEGACY_LIVE_CHECK"):
            with self.subTest(scope=scope), tempfile.TemporaryDirectory() as directory:
                path = Path(directory) / "output"
                env = {"GITHUB_OUTPUT": str(path)}
                if scope:
                    env[scope] = "true"
                with patch.dict(os.environ, env, clear=True):
                    main()
                outputs = dict(line.split("=", 1) for line in path.read_text().splitlines())
                self.assertEqual(outputs["max_parallel"], "1")
                self.assertGreater(len(json.loads(outputs["matrix"])), 0)

    def test_conflicting_diagnostics_do_not_launch(self):
        with self.assertRaisesRegex(AssertionError, "Choose one diagnostic scope"):
            select_matrix({"GPU_BACKEND_CHECK": "true", "RECORDED_LIVE_60": "true"})
