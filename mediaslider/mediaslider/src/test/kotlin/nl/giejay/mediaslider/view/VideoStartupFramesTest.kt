package nl.giejay.mediaslider.view

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoStartupFramesTest {
    @Test
    fun reportingPreviewDoesNotCountAsARenderedVideoFrame() {
        var clock = 10L
        val frames = VideoStartupFrames({}, { clock })
        frames.setActive(true)
        clock += 100L
        frames.reportPoster()
        assertFalse(frames.renderedFrame)
        frames.renderedFrame = true
        assertTrue(frames.renderedFrame)
    }

    @Test
    fun changingSourceResetsBothFrameEvidenceAndRotationProbe() {
        var resets = 0
        val frames = VideoStartupFrames({ resets++ }, { 10L })
        frames.renderedFrame = true
        frames.reset()
        assertFalse(frames.renderedFrame)
        assertEquals(1, resets)
    }
}
