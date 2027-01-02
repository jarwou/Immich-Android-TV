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
    fun toneMappedPreviewAndShiftedMotionIdentifyTheLostHalfTurn() {
        val preview = syntheticLandscape(0, false)
        val decoded = syntheticLandscape(1, true)
        val inverted = compareLandscapeFrames(preview, decoded.reversedArray())
        assertThat(inverted?.gradientMatch).isEqualTo(LandscapeFrameMatch.INVERTED)
        assertThat(inverted?.match).isEqualTo(LandscapeFrameMatch.INVERTED)
        val upright = compareLandscapeFrames(preview, decoded)
        assertThat(upright?.gradientMatch).isEqualTo(LandscapeFrameMatch.UPRIGHT)
        assertThat(upright?.match).isEqualTo(LandscapeFrameMatch.UPRIGHT)
    }

    @Test
    fun gradientFallbackRejectsBlackSymmetricAndUnrelatedScenes() {
        val preview = syntheticLandscape(0, false)
        val black = IntArray(preview.size)
        val stripes = IntArray(preview.size) { if (it % 32 < 16) 0xffffff else 0 }
        val symmetric = IntArray(preview.size) { if (it % 32 in 8..23) 0xffffff else 0 }
        assertThat(compareLandscapeLumaGradients(preview, black)).isEqualTo(LandscapeFrameMatch.INCONCLUSIVE)
        assertThat(compareLandscapeLumaGradients(preview, stripes)).isEqualTo(LandscapeFrameMatch.INCONCLUSIVE)
        assertThat(compareLandscapeLumaGradients(symmetric, symmetric)).isEqualTo(LandscapeFrameMatch.INCONCLUSIVE)
    }

    private fun syntheticLandscape(offset: Int, toneMapped: Boolean): IntArray = IntArray(32 * 18) { index ->
        val x = index % 32
        val y = index / 32
        val light = when {
            y < 4 -> 35
            x < 10 && y < 12 -> 90
            x in (14 + offset)..(18 + offset) && y in 8..10 -> 170
            y < 13 -> 130
            else -> 195
        }
        val value = if (toneMapped) 120 + light * light / 600 else light
        value * 0x010101
    }

    @Test
    fun rejectsEmptyOrMismatchedSamples() {
        assertThat(compareLandscapeFrames(intArrayOf(), intArrayOf())).isNull()
        assertThat(compareLandscapeFrames(reference, intArrayOf(0))).isNull()
    }
}
