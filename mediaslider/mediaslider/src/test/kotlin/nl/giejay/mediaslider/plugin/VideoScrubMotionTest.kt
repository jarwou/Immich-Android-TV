package nl.giejay.mediaslider.plugin

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VideoScrubMotionTest {
    @Test
    fun normalHoldAcceleratesFromHalfSecondsWithoutDecoderFeedback() {
        val motion = VideoScrubMotion(5_000, 30_000, true, VideoReviewSpeed.NORMAL)
        val positions = List(9) { motion.advance() }
        assertThat(positions).containsExactly(
            5_500L, 6_000L, 6_500L, 7_500L, 8_500L, 9_500L, 10_500L, 12_500L, 14_500L,
        ).inOrder()
        assertThat(motion.targetMs).isEqualTo(14_500L)
        assertThat(motion.hasMoved).isTrue()
    }

    @Test
    fun slowMotionHoldBeginsAtTenthsAndAcceleratesInBothDirections() {
        for (speed in listOf(VideoReviewSpeed.HALF, VideoReviewSpeed.QUARTER)) {
            val forward = VideoScrubMotion(5_000, 30_000, true, speed)
            val backward = VideoScrubMotion(5_000, 30_000, false, speed)
            assertThat(List(8) { forward.advance() }).containsExactly(
                5_100L, 5_200L, 5_300L, 5_800L, 6_300L, 6_800L, 7_300L, 8_300L,
            ).inOrder()
            assertThat(List(8) { backward.advance() }).containsExactly(
                4_900L, 4_800L, 4_700L, 4_200L, 3_700L, 3_200L, 2_700L, 1_700L,
            ).inOrder()
        }
    }

    @Test
    fun holdsStopAtClipBoundariesWithoutRepeatingRequestsOrSeekingToEnd() {
        val forward = VideoScrubMotion(9_800, 10_000, true, VideoReviewSpeed.NORMAL)
        assertThat(forward.advance()).isEqualTo(9_900L)
        repeat(10) { assertThat(forward.advance()).isNull() }
        assertThat(forward.targetMs).isEqualTo(9_900L)
        val backward = VideoScrubMotion(100, 10_000, false, VideoReviewSpeed.NORMAL)
        assertThat(backward.advance()).isEqualTo(0L)
        repeat(10) { assertThat(backward.advance()).isNull() }
        assertThat(backward.targetMs).isEqualTo(0L)
    }

    @Test
    fun forwardHoldInsideEndMarginNeverMovesBackward() {
        val motion = VideoScrubMotion(9_950, 10_000, true, VideoReviewSpeed.NORMAL)
        assertThat(motion.advance()).isNull()
        assertThat(motion.targetMs).isEqualTo(9_950L)
        assertThat(motion.hasMoved).isFalse()
    }
}
