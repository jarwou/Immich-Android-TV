package nl.giejay.mediaslider.view

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SlideshowPreloadPolicyTest {
    @Test
    fun selectsOnlyAnAdjacentPageInTheRunningDirection() {
        assertThat(adjacentPreloadIndex(1, 4, SlideshowDirection.FORWARD)).isEqualTo(2)
        assertThat(adjacentPreloadIndex(1, 4, SlideshowDirection.BACKWARD)).isEqualTo(0)
        assertThat(adjacentPreloadIndex(3, 4, SlideshowDirection.FORWARD)).isNull()
        assertThat(adjacentPreloadIndex(0, 4, SlideshowDirection.BACKWARD)).isNull()
        assertThat(adjacentPreloadIndex(1, 4, null)).isNull()
    }

    @Test
    fun waitsForTheCurrentVideoToBeBufferedRatherThanCompetingForTheTranscoder() {
        assertThat(hasCompleteVideoBuffer(12_000, 4_000)).isFalse()
        assertThat(hasCompleteVideoBuffer(12_000, 11_900)).isTrue()
        assertThat(hasCompleteVideoBuffer(-1, 0)).isFalse()
    }

    @Test
    fun onlyRetainsCompleteRecentClipsForReplay() {
        assertThat(canRetainLiveClip(7_000, 7_000, 7_000, false)).isTrue()
        assertThat(canRetainLiveClip(20_000, 20_000, 15_000, false)).isFalse()
        assertThat(canRetainLiveClip(7_000, 4_000, 3_000, false)).isFalse()
        assertThat(canRetainLiveClip(7_000, 7_000, 7_000, true)).isFalse()
    }
}
