import os
from pathlib import Path
import tempfile
import unittest

from encoder_baseline import encoder_args, segment_timing


class EncoderBaselineTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.playlist = self.directory / "playlist.m3u8"
        (self.directory / "init.mp4").write_bytes(b"init")
        self.playlist.write_text("#EXTM3U\n#EXTINF:2.0,\nseg_0.m4s\n"
                                 "#EXTINF:2.0,\nseg_1.m4s\n#EXTINF:2.0,\nseg_2.m4s\n"
                                 "#EXT-X-ENDLIST\n")
        for index, completion in enumerate((102.0, 105.0, 108.0)):
            path = self.directory / f"seg_{index}.m4s"
            path.write_bytes(b"segment")
            os.utime(path, (completion, completion))

    def test_reports_slow_producer_without_relabelling_it(self):
        report = segment_timing(self.playlist, 100.0, 8.0)
        self.assertEqual(report["media_seconds"], 6)
        self.assertEqual(report["first_segment_seconds"], 2)
        self.assertEqual(report["median_segment_seconds"], 3)
        self.assertEqual(report["maximum_segment_seconds"], 3)
        self.assertEqual(report["steady_media_rate"], 0.667)
        self.assertEqual(report["overall_media_rate"], 0.75)

    def test_rejects_incomplete_playlist(self):
        self.playlist.write_text(self.playlist.read_text().replace("#EXT-X-ENDLIST", ""))
        with self.assertRaises(ValueError):
            segment_timing(self.playlist, 100, 8)

    def test_rejects_missing_segment(self):
        (self.directory / "seg_1.m4s").unlink()
        with self.assertRaises(FileNotFoundError):
            segment_timing(self.playlist, 100, 8)

    def test_preserves_observed_quality_settings(self):
        args = encoder_args("avc-4k60", "out", "60000/1001", 120)
        for flag, value in (("-c:v", "libx264"), ("-crf", "23"), ("-maxrate", "8000k"),
                            ("-threads", "2"), ("-r", "60000/1001"), ("-g", "120"),
                            ("-vf", "scale=-2:1080"), ("-hls_time", "2")):
            self.assertEqual(args[args.index(flag) + 1], value)


if __name__ == "__main__":
    unittest.main()
