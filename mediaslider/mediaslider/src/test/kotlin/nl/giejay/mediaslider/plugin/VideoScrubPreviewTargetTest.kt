package nl.giejay.mediaslider.plugin

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VideoScrubPreviewTargetTest {
    @Test
    fun distinctTargetsAreImmediatelyOfferedToMedia3InBothDirections() {
        val targets = VideoScrubPreviewTarget()
        assertThat(targets.next(5_000)).isEqualTo(5_000L)
        assertThat(targets.next(5_033)).isEqualTo(5_033L)
        assertThat(targets.next(5_066)).isEqualTo(5_066L)
        assertThat(targets.next(5_033)).isEqualTo(5_033L)
        assertThat(targets.next(5_000)).isEqualTo(5_000L)
    }

    @Test
    fun repeatedPositionsWithinOneFrameDoNotCauseDecoderWork() {
        val targets = VideoScrubPreviewTarget()
        val cadence = VideoFrameStep(30f)
        val initial = targets.next(cadence.previewTarget(101, 10_000))
        assertThat(initial).isNotNull()
        assertThat(targets.next(cadence.previewTarget(110, 10_000))).isNull()
        val next = targets.next(cadence.previewTarget(140, 10_000))
        assertThat(next).isNotNull()
        assertThat(next).isNotEqualTo(initial)
    }

    @Test
    fun boundaryIsOfferedOncePerHoldAndAgainOnNextHold() {
        val targets = VideoScrubPreviewTarget()
        assertThat(targets.next(0)).isEqualTo(0L)
        assertThat(targets.next(0)).isNull()
        assertThat(VideoScrubPreviewTarget().next(0)).isEqualTo(0L)
    }
}
