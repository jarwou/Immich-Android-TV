package nl.giejay.android.tv.immich.ui.components

import androidx.compose.ui.unit.IntSize
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ThumbnailDecodeSizeTest {

    @Test
    fun keepsLandscapeTilesRectangularAndRoundsUp() {
        assertThat(thumbnailDecodeSize(300, 170)).isEqualTo(IntSize(320, 192))
    }

    @Test
    fun keepsPortraitTilesRectangular() {
        assertThat(thumbnailDecodeSize(110, 240)).isEqualTo(IntSize(128, 256))
    }

    @Test
    fun sharesBucketsForSimilarTileSizes() {
        assertThat(thumbnailDecodeSize(301, 180)).isEqualTo(thumbnailDecodeSize(320, 192))
    }

    @Test
    fun respectsTheExistingDecodeLimitAndUnknownDimensions() {
        assertThat(thumbnailDecodeSize(1280, 720)).isEqualTo(IntSize(640, 640))
        assertThat(thumbnailDecodeSize(0, -1)).isEqualTo(IntSize(640, 640))
    }
}
