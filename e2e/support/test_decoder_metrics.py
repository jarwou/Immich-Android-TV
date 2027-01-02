import unittest

from decoder_metrics import decoder_summaries


class DecoderMetricsTest(unittest.TestCase):
    def test_reports_decoder_counts_from_android_dump(self):
        line = ("2226: {codec, (01-01 08:24:19.435), "
                "(android.media.mediacodec.codec=c2.goldfish.h264.decoder, "
                "android.media.mediacodec.width=1920, android.media.mediacodec.height=1080, "
                "android.media.mediacodec.frame-rate=2.997000e+01, "
                "android.media.mediacodec.frames-dropped=335, "
                "android.media.mediacodec.frames-rendered=225, "
                "android.media.mediacodec.frames-skipped=181)}")
        self.assertEqual(decoder_summaries(line), [
            "DECODER codec=c2.goldfish.h264.decoder width=1920 height=1080 "
            "frame-rate=2.997000e+01 frames-rendered=225 frames-dropped=335 frames-skipped=181",
        ])

    def test_ignores_unrelated_and_incomplete_media_entries(self):
        self.assertEqual(decoder_summaries(
            "android.media.mediacodec.codec=c2.android.aac.decoder\n"
            "android.media.other=1\n"
            "android.media.mediacodec.frames-dropped=12"
        ), [])

    def test_preserves_partial_decoder_counts_without_fabricating_values(self):
        self.assertEqual(decoder_summaries(
            "android.media.mediacodec.codec=c2.goldfish.h264.decoder, "
            "android.media.mediacodec.frames-dropped=10"
        ), ["DECODER codec=c2.goldfish.h264.decoder frames-dropped=10"])


if __name__ == "__main__":
    unittest.main()
