package nl.giejay.mediaslider.plugin

import com.google.common.truth.Truth.assertThat
import kotlin.math.ceil
import org.junit.Test

class VideoFrameStepTest {
    @Test
    fun successiveStepsSelectOneFrameWithoutRoundingDrift() {
        for (fps in listOf(24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f, 120f)) {
            val step = VideoFrameStep(fps)
            var position = 0L
            for (frame in 1..300) {
                position = step.target(position, 60_000, true)
                assertThat(ceil(position * fps / 1_000.0).toInt()).isEqualTo(frame)
            }
            for (frame in 299 downTo 0) {
                position = step.target(position, 60_000, false)
                assertThat(ceil(position * fps / 1_000.0).toInt()).isEqualTo(frame)
            }
        }
    }

    @Test
    fun invalidOrImplausibleFrameRatesFallbackToThirty() {
        for (fps in listOf(Float.NaN, Float.POSITIVE_INFINITY, -1f, 0f, 90_000f)) {
            assertThat(VideoFrameStep(fps).target(0, 1_000, true))
                .isEqualTo(VideoFrameStep(30f).target(0, 1_000, true))
        }
    }

    @Test
    fun frameSteppingStaysInsideClip() {
        val step = VideoFrameStep(60f)
        assertThat(step.target(0, 1_000, false)).isEqualTo(0L)
        assertThat(step.target(1_000, 1_000, true)).isLessThan(1_000L)
        assertThat(step.target(0, 0, true)).isEqualTo(0L)
    }
}
