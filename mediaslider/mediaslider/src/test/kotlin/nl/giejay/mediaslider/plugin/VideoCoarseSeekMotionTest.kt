package nl.giejay.mediaslider.plugin

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VideoCoarseSeekMotionTest {
    @Test
    fun thirtyMinuteVideoMovesFifteenMinutesInTenTapsOrFiveSecondsHeld() {
        val duration = 1_800_000L
        var position = 0L
        repeat(10) {
            position = VideoCoarseSeekMotion(position, duration, true).tapTarget()
        }
        assertThat(position).isEqualTo(900_000L)
        val forward = VideoCoarseSeekMotion(0L, duration, true)
        forward.advance(5_000L)
        assertThat(forward.targetMs).isEqualTo(900_000L)
        val reverse = VideoCoarseSeekMotion(duration, duration, false)
        reverse.advance(5_000L)
        assertThat(reverse.targetMs).isEqualTo(900_000L)
    }

    @Test
    fun shortClipTapsAndLongHoldsStayWithinSafeBounds() {
        assertThat(VideoCoarseSeekMotion(2_000L, 20_000L, true).tapTarget()).isEqualTo(7_000L)
        assertThat(VideoCoarseSeekMotion(1_000L, 20_000L, false).tapTarget()).isEqualTo(0L)
        val forward = VideoCoarseSeekMotion(19_500L, 20_000L, true)
        forward.advance(20_000L)
        assertThat(forward.targetMs).isEqualTo(19_900L)
        val atEnd = VideoCoarseSeekMotion(19_950L, 20_000L, true)
        atEnd.advance(20_000L)
        assertThat(atEnd.hasMoved).isFalse()
    }

    @Test
    fun coarseTapsAreBoundedForVeryLongClips() {
        assertThat(VideoCoarseSeekMotion(0L, 10_800_000L, true).tapTarget()).isEqualTo(120_000L)
    }
}
