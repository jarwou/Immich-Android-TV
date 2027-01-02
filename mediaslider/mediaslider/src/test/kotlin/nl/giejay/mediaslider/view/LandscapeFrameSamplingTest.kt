package nl.giejay.mediaslider.view

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LandscapeFrameSamplingTest {
    private val reference = intArrayOf(0x0000ff, 0x0000ff, 0xffaa00, 0xffaa00)

    @Test
    fun missingFirstBufferAndStalledSecondCopyDoNotPreventCorrectingThirdFrame() = runTest {
        var attempts = 0
        val match = sampleLandscapeFrames(reference, capture = {
            when (++attempts) {
                1 -> null
                2 -> awaitCancellation()
                else -> reference.reversedArray()
            }
        })
        assertThat(match).isEqualTo(LandscapeFrameMatch.INVERTED)
        assertThat(attempts).isEqualTo(3)
        assertThat(currentTime).isLessThan(650L)
    }

    @Test
    fun uprightFrameStopsSamplingWithoutApplyingAnyCorrection() = runTest {
        var attempts = 0
        val match = sampleLandscapeFrames(reference, capture = {
            attempts++
            reference.copyOf()
        })
        assertThat(match).isEqualTo(LandscapeFrameMatch.UPRIGHT)
        assertThat(attempts).isEqualTo(1)
        assertThat(currentTime).isEqualTo(0L)
    }

    @Test
    fun stalledOrUnavailableFramesFailOpenWithBoundedSampling() = runTest {
        var attempts = 0
        val match = sampleLandscapeFrames(reference, capture = {
            attempts++
            awaitCancellation()
        })
        assertThat(match).isEqualTo(LandscapeFrameMatch.INCONCLUSIVE)
        assertThat(attempts).isEqualTo(4)
        assertThat(currentTime).isAtMost(2_000L)
    }
}
