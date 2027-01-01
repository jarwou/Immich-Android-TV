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
        assertThat(confirmsInvertedLandscape(reference, reference.reversedArray())).isTrue()
    }

    @Test
    fun bakedAndNormalLandscapeRemainUnchanged() {
        assertThat(confirmsInvertedLandscape(reference, reference.copyOf())).isFalse()
    }

    @Test
    fun toleratesSmallCompressionAndMotionDifferences() {
        val decoded = reference.reversedArray().also {
            it[0] = 0xf5a100
            it[5] = 0xff0000
        }
        assertThat(confirmsInvertedLandscape(reference, decoded)).isTrue()
    }

    @Test
    fun rejectsSimilarButUnrelatedFrameAndSymmetricPreview() {
        val unrelated = IntArray(reference.size) { 0x444444 }
        assertThat(confirmsInvertedLandscape(reference, unrelated)).isFalse()
        assertThat(confirmsInvertedLandscape(unrelated, unrelated.reversedArray())).isFalse()
    }

    @Test
    fun rejectsEmptyOrMismatchedSamples() {
        assertThat(confirmsInvertedLandscape(intArrayOf(), intArrayOf())).isFalse()
        assertThat(confirmsInvertedLandscape(reference, intArrayOf(0))).isFalse()
    }
}
