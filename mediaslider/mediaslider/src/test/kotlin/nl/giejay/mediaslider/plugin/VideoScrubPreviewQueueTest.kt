package nl.giejay.mediaslider.plugin

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VideoScrubPreviewQueueTest {
    @Test
    fun latestReverseTargetReplacesPendingTargetsWhileDecoderRenders() {
        val queue = VideoScrubPreviewQueue()
        queue.offer(5_000)
        assertThat(queue.next(0, true)).isEqualTo(5_000L)
        queue.offer(4_950)
        assertThat(queue.next(66, true)).isNull()
        queue.offer(4_900)
        assertThat(queue.next(132, true)).isNull()
        queue.onFrameRendered()
        assertThat(queue.next(198, true)).isEqualTo(4_900L)
    }

    @Test
    fun blockedBoundaryTargetIsRetriedWhenHlsIsReady() {
        val queue = VideoScrubPreviewQueue()
        queue.offer(0)
        assertThat(queue.next(0, false)).isNull()
        assertThat(queue.next(500, false)).isNull()
        assertThat(queue.next(600, true)).isEqualTo(0L)
        queue.onFrameRendered()
        assertThat(queue.next(700, true)).isNull()
    }

    @Test
    fun missingFrameCallbackCannotPermanentlyBlockPreviewButBufferingCan() {
        val queue = VideoScrubPreviewQueue(frameAckTimeoutMs = 300)
        queue.offer(1_000)
        assertThat(queue.next(0, true)).isEqualTo(1_000L)
        queue.offer(1_100)
        assertThat(queue.next(299, true)).isNull()
        assertThat(queue.next(300, false)).isNull()
        assertThat(queue.next(301, true)).isEqualTo(1_100L)
    }

    @Test
    fun repeatedPositionsWithinOneFrameDoNotCauseDecoderWork() {
        val queue = VideoScrubPreviewQueue()
        val cadence = VideoFrameStep(30f)
        queue.offer(cadence.previewTarget(101, 10_000))
        val initial = queue.next(0, true)
        assertThat(initial).isNotNull()
        queue.onFrameRendered()
        queue.offer(cadence.previewTarget(110, 10_000))
        assertThat(queue.next(66, true)).isNull()
        queue.offer(cadence.previewTarget(140, 10_000))
        assertThat(queue.next(132, true)).isNotEqualTo(initial)
    }
}
