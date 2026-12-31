package nl.giejay.mediaslider.plugin

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Locale

class VideoReviewTimingTest {
    @Test
    fun cyclesNormalHalfQuarterAndNormal() {
        assertThat(VideoReviewSpeed.NORMAL.next()).isEqualTo(VideoReviewSpeed.HALF)
        assertThat(VideoReviewSpeed.HALF.next()).isEqualTo(VideoReviewSpeed.QUARTER)
        assertThat(VideoReviewSpeed.QUARTER.next()).isEqualTo(VideoReviewSpeed.NORMAL)
        assertThat(VideoReviewSpeed.from(0.5f)).isEqualTo(VideoReviewSpeed.HALF)
    }

    @Test
    fun seekTicksAreHalfSecondsAndClampAtTheEnd() {
        assertThat(videoSeekTick(2_500)).isEqualTo(5)
        assertThat(videoSeekPosition(6, 15_000)).isEqualTo(3_000L)
        assertThat(videoSeekPosition(4, 15_000)).isEqualTo(2_000L)
        assertThat(videoSeekMax(2_250)).isEqualTo(5)
        assertThat(videoSeekPosition(5, 2_250)).isEqualTo(2_250L)
        assertThat(videoSeekPosition(-1, 15_000)).isEqualTo(0L)
    }

    @Test
    fun timelineTicksRemainPreciseAtAllPlaybackSpeeds() {
        assertThat(videoSeekTick(2_310, VIDEO_TIMELINE_TICK_MS)).isEqualTo(231)
        assertThat(videoSeekMax(2_255, VIDEO_TIMELINE_TICK_MS)).isEqualTo(226)
        assertThat(videoSeekPosition(225, 2_255, VIDEO_TIMELINE_TICK_MS)).isEqualTo(2_250L)
        assertThat(videoSeekPosition(226, 2_255, VIDEO_TIMELINE_TICK_MS)).isEqualTo(2_255L)
    }

    @Test
    fun displaysFractionalSecondsSoReviewersCanSeeTheSeekStep() {
        assertThat(formatReviewTime(62_500, Locale.US)).isEqualTo("1:02.5")
        assertThat(formatReviewTime(62_517, Locale.US, precise = true)).isEqualTo("1:02.517")
    }
}
