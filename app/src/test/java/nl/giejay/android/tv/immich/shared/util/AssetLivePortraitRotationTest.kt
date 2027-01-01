package nl.giejay.android.tv.immich.shared.util

import arrow.core.right
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import nl.giejay.android.tv.immich.api.model.Asset
import nl.giejay.android.tv.immich.api.model.AssetExifInfo
import nl.giejay.mediaslider.model.LivePortraitRotation
import nl.giejay.mediaslider.model.PortraitQuarterTurn
import org.junit.After
import org.junit.Test

class AssetLivePortraitRotationTest {
    @After
    fun tearDown() = AssetDetailCache.clear()

    @Test
    fun mapsActualPortraitOrientationNotTheDefaultSliderOrientation() {
        assertThat(portrait(6).livePortraitRotation()).isEqualTo(
            LivePortraitRotation.Known(PortraitQuarterTurn.CLOCKWISE),
        )
        assertThat(portrait(8).livePortraitRotation()).isEqualTo(
            LivePortraitRotation.Known(PortraitQuarterTurn.COUNTER_CLOCKWISE),
        )
        assertThat(portrait(1).livePortraitRotation()).isNull()
    }

    @Test
    fun doesNotCorrectPhotosLandscapeOrUnknownSize() {
        assertThat(portrait(6).copy(type = "IMAGE").livePortraitRotation()).isNull()
        assertThat(portrait(6).copy(width = 3840, height = 2160).livePortraitRotation()).isNull()
        assertThat(Asset(id = "unknown", type = "VIDEO").livePortraitRotation()).isNull()
    }

    @Test
    fun supportsOldServersThatOnlySendStoredDimensions() {
        assertThat(portrait(6).copy(width = null, height = null).livePortraitRotation()).isEqualTo(
            LivePortraitRotation.Known(PortraitQuarterTurn.CLOCKWISE),
        )
    }

    @Test
    fun thinTimelineAssetLooksUpTheActualOrientationOnlyWhenRequested() = runTest {
        var calls = 0
        AssetDetailCache.fetchAsset = {
            calls++
            portrait(8).right()
        }
        val partial = Asset(
            id = "portrait",
            type = "VIDEO",
            exifInfo = AssetExifInfo(exifImageWidth = 562, exifImageHeight = 1000),
        )
        val lookup = partial.livePortraitRotation() as LivePortraitRotation.Lookup
        assertThat(calls).isEqualTo(0)
        assertThat(lookup.resolve()).isEqualTo(PortraitQuarterTurn.COUNTER_CLOCKWISE)
        assertThat(calls).isEqualTo(1)
    }

    @Test
    fun absentOrientationFromDetailDoesNotInventRotation() = runTest {
        AssetDetailCache.fetchAsset = { portrait(null).right() }
        val lookup = portrait(null).livePortraitRotation() as LivePortraitRotation.Lookup
        assertThat(lookup.resolve()).isNull()
    }

    @Test
    fun onlyUncertainLandscapeSourcesAreEligibleForPixelComparison() {
        val landscape = portrait(null).copy(width = 3840, height = 2160)
        assertThat(landscape.mayHaveLostLandscapeRotation()).isTrue()
        assertThat(landscape.copy(exifInfo = AssetExifInfo(orientation = 3)).mayHaveLostLandscapeRotation()).isTrue()
        assertThat(landscape.copy(exifInfo = AssetExifInfo(orientation = 1)).mayHaveLostLandscapeRotation()).isFalse()
        assertThat(landscape.copy(exifInfo = AssetExifInfo(orientation = 6)).mayHaveLostLandscapeRotation()).isFalse()
        assertThat(landscape.copy(type = "IMAGE").mayHaveLostLandscapeRotation()).isFalse()
        assertThat(portrait(null).mayHaveLostLandscapeRotation()).isFalse()
        assertThat(Asset(id = "unknown", type = "VIDEO").mayHaveLostLandscapeRotation()).isFalse()
    }

    private fun portrait(orientation: Int?) = Asset(
        id = "portrait",
        type = "VIDEO",
        width = 2160,
        height = 3840,
        exifInfo = AssetExifInfo(orientation = orientation, exifImageWidth = 3840, exifImageHeight = 2160),
    )
}
