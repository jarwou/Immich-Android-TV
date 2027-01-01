import unittest

from verify_graphics_backend import verify_swangle


class GraphicsBackendTests(unittest.TestCase):
    def test_accepts_observed_angle_backend(self):
        # Driver identity observed in run 53127991151, with host Vulkan
        # selection distinct from GLES and the guest's Vulkan feature disabled.
        report = (
            "emuglConfig_init: vulkan_mode_selected:lavapipe gles_mode_selected:swangle\n"
            "GLES: Google (Google Inc. (Google)), Android Emulator OpenGL ES Translator "
            "(ANGLE (Google, Vulkan 1.2.0 (SwiftShader Device (Subzero) (0x0000C0DE)), "
            "SwiftShader driver-5.0.0)), OpenGL ES 3.1"
        )
        self.assertIn("ANGLE", verify_swangle(report))

    def test_rejects_previous_direct_swiftshader_backend(self):
        report = "GLES: Google, Android Emulator OpenGL ES Translator (Google SwiftShader), OpenGL ES 3.0"
        with self.assertRaisesRegex(ValueError, "Expected ANGLE"):
            verify_swangle(report)

    def test_does_not_accept_a_requested_mode_without_observed_gles(self):
        with self.assertRaisesRegex(ValueError, "identifiable GLES"):
            verify_swangle("emuglConfig_init: vulkan_mode_selected:lavapipe gles_mode_selected:swangle")

    def test_rejects_a_different_angle_driver(self):
        with self.assertRaisesRegex(ValueError, "Expected ANGLE"):
            verify_swangle("GLES: ANGLE (Mesa llvmpipe), OpenGL ES 3.1")
