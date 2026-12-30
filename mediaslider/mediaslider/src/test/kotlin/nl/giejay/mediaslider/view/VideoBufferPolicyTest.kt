package nl.giejay.mediaslider.view

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VideoBufferPolicyTest {
    @Test
    fun normalPlaybackKeepsMedia3DefaultsEvenIfLiveIsAvailableButDisabled() {
        assertThat(VideoBufferPolicy.forVideo(false, true, false)).isNull()
        assertThat(VideoBufferPolicy.forVideo(true, false, false)).isNull()
    }

    @Test
    fun livePlaybackBuffersMultipleSegmentsAndRetainsRecentFootage() {
        val policy = requireNotNull(VideoBufferPolicy.forVideo(true, true, false))
        assertThat(policy.startMs).isEqualTo(4_000)
        assertThat(policy.rebufferMs).isEqualTo(6_000)
        assertThat(policy.minMs).isAtLeast(policy.rebufferMs)
        assertThat(policy.maxMs).isAtLeast(policy.minMs)
        assertThat(policy.maxMs).isEqualTo(30_000)
        assertThat(policy.backBufferMs).isEqualTo(8_000)
        assertThat(policy.targetBytes).isEqualTo(32 * 1024 * 1024)
    }

    @Test
    fun largeBufferPreferenceStillAppliesToLiveAndNormalPlayback() {
        val live = requireNotNull(VideoBufferPolicy.forVideo(true, true, true))
        val normal = requireNotNull(VideoBufferPolicy.forVideo(false, true, true))
        assertThat(live.maxMs).isEqualTo(300_000)
        assertThat(live.targetBytes).isNull()
        assertThat(live.rebufferMs).isEqualTo(6_000)
        assertThat(normal.maxMs).isEqualTo(300_000)
        assertThat(normal.minMs).isEqualTo(10_000)
        assertThat(normal.startMs).isEqualTo(4_000)
        assertThat(normal.rebufferMs).isEqualTo(4_000)
        assertThat(normal.backBufferMs).isEqualTo(0)
        assertThat(normal.targetBytes).isNull()
    }
}
