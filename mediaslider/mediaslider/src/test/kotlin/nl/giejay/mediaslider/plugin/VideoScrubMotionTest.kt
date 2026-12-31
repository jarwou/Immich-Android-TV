package nl.giejay.mediaslider.plugin

import com.google.common.truth.Truth.assertThat
import nl.giejay.mediaslider.config.VideoScrubSpeed
import org.junit.Test

class VideoScrubMotionTest {
    @Test
    fun allHoldSpeedsAreConstantInBothDirections() {
        for (speed in VideoScrubSpeed.entries) {
            val forward = VideoScrubMotion(20_000, 60_000, true, speed)
            val backward = VideoScrubMotion(20_000, 60_000, false, speed)
            for (elapsed in listOf(125L, 250L, 500L, 1_000L, 2_000L, 4_000L)) {
                val distance = elapsed * speed.percent / 100
                assertThat(forward.advance(elapsed)).isEqualTo(20_000L + distance)
                assertThat(backward.advance(elapsed)).isEqualTo(20_000L - distance)
            }
        }
    }

    @Test
    fun delayedPreviewTicksDoNotChangeTheScrubSpeed() {
        val motion = VideoScrubMotion(5_000, 30_000, true, VideoScrubSpeed.DOUBLE)
        assertThat(motion.advance(125)).isEqualTo(5_250L)
        assertThat(motion.advance(1_000)).isEqualTo(7_000L)
        assertThat(motion.advance(1_000)).isNull()
        assertThat(motion.advance(3_000)).isEqualTo(11_000L)
        assertThat(motion.hasMoved).isTrue()
    }

    @Test
    fun holdsStopAtClipBoundariesWithoutRepeatingRequestsOrSeekingToEnd() {
        val forward = VideoScrubMotion(9_800, 10_000, true, VideoScrubSpeed.DOUBLE)
        assertThat(forward.advance(125)).isEqualTo(9_900L)
        repeat(10) { assertThat(forward.advance(250L * (it + 1))).isNull() }
        assertThat(forward.targetMs).isEqualTo(9_900L)
        val backward = VideoScrubMotion(100, 10_000, false, VideoScrubSpeed.DOUBLE)
        assertThat(backward.advance(125)).isEqualTo(0L)
        repeat(10) { assertThat(backward.advance(250L * (it + 1))).isNull() }
        assertThat(backward.targetMs).isEqualTo(0L)
    }

    @Test
    fun forwardHoldInsideEndMarginNeverMovesBackward() {
        val motion = VideoScrubMotion(9_950, 10_000, true, VideoScrubSpeed.DOUBLE)
        assertThat(motion.advance(125)).isNull()
        assertThat(motion.targetMs).isEqualTo(9_950L)
        assertThat(motion.hasMoved).isFalse()
    }
}
