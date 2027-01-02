package nl.giejay.mediaslider.view

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LandscapeFrameComparisonTest {
    private val reference = intArrayOf(
        0x0000ff, 0x0000ff, 0x3333dd, 0x0000ff,
        0x0000ff, 0x0000ff, 0x0000ff, 0x5555aa,
        0xffaa00, 0xffaa00, 0xaa7700, 0xffaa00,
        0xffaa00, 0xffaa00, 0xffaa00, 0xffaa00,
    )

    @Test
    fun lostMatrixIsConfirmedByReversedPixels() {
        assertThat(compareLandscapeFrames(reference, reference.reversedArray())?.match)
            .isEqualTo(LandscapeFrameMatch.INVERTED)
    }

    @Test
    fun bakedAndNormalLandscapeRemainUnchanged() {
        assertThat(compareLandscapeFrames(reference, reference.copyOf())?.match)
            .isEqualTo(LandscapeFrameMatch.UPRIGHT)
    }

    @Test
    fun toleratesSmallCompressionAndMotionDifferences() {
        val decoded = reference.reversedArray().also {
            it[0] = 0xf5a100
            it[5] = 0xff0000
        }
        assertThat(compareLandscapeFrames(reference, decoded)?.match)
            .isEqualTo(LandscapeFrameMatch.INVERTED)
    }

    @Test
    fun rejectsSimilarButUnrelatedFrameAndSymmetricPreview() {
        val unrelated = IntArray(reference.size) { 0x444444 }
        assertThat(compareLandscapeFrames(reference, unrelated)?.match)
            .isEqualTo(LandscapeFrameMatch.INCONCLUSIVE)
        assertThat(compareLandscapeFrames(unrelated, unrelated.reversedArray())?.match)
            .isEqualTo(LandscapeFrameMatch.INCONCLUSIVE)
    }

    @Test
    fun blankFirstSampleDoesNotDecideOrientation() {
        val blank = IntArray(reference.size)
        assertThat(compareLandscapeFrames(reference, blank)?.match)
            .isEqualTo(LandscapeFrameMatch.INCONCLUSIVE)
        assertThat(compareLandscapeFrames(reference, reference.reversedArray())?.match)
            .isEqualTo(LandscapeFrameMatch.INVERTED)
    }

    @Test
    fun rejectsEmptyOrMismatchedSamples() {
        assertThat(compareLandscapeFrames(intArrayOf(), intArrayOf())).isNull()
        assertThat(compareLandscapeFrames(reference, intArrayOf(0))).isNull()
    }
}
