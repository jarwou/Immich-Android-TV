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
    fun slowMotionUsesTenthsWhileNormalSpeedRetainsHalfSeconds() {
        assertThat(VideoReviewSpeed.NORMAL.seekStepMs).isEqualTo(500L)
        assertThat(VideoReviewSpeed.HALF.seekStepMs).isEqualTo(100L)
        assertThat(VideoReviewSpeed.QUARTER.seekStepMs).isEqualTo(100L)
        val step = VideoReviewSpeed.HALF.seekStepMs
        assertThat(videoSeekTick(2_300, step)).isEqualTo(23)
        assertThat(videoSeekMax(2_250, step)).isEqualTo(23)
        assertThat(videoSeekPosition(22, 2_250, step)).isEqualTo(2_200L)
        assertThat(videoSeekPosition(23, 2_250, step)).isEqualTo(2_250L)
    }

    @Test
    fun displaysFractionalSecondsSoReviewersCanSeeTheSeekStep() {
        assertThat(formatReviewTime(62_500, Locale.US)).isEqualTo("1:02.5")
    }
}
