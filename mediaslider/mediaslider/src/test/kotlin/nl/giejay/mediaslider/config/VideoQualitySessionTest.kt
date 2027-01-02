package nl.giejay.mediaslider.config

import nl.giejay.mediaslider.model.SliderItem
import nl.giejay.mediaslider.model.SliderItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoQualitySessionTest {
    private val urls = VideoQualitySources("original", "live", "server")

    private fun item(id: String = "clip", forceOriginal: Boolean = false) = SliderItem(
        id = id,
        url = if (forceOriginal) urls.original else urls.server,
        type = SliderItemType.VIDEO,
        orientation = 1,
        metaData = emptyMap(),
        thumbnailUrl = null,
        isPanorama = false,
        liveVideoUrl = urls.live.takeUnless { forceOriginal },
        qualitySources = urls,
    )

    @Test
    fun preservesLegacySettingsUntilExplicitSelection() {
        val session = VideoQualitySession()
        assertEquals(listOf("live", "server"), session.sources(item(), true).map { it.url })
        assertEquals(listOf("server"), session.sources(item(), false).map { it.url })
        assertEquals(listOf("original"), session.sources(item(forceOriginal = true), true).map { it.url })
    }

    @Test
    fun checkedQualityReflectsLegacyPlaybackWithoutChangingItsPreference() {
        val session = VideoQualitySession()
        assertEquals(VideoQuality.LIVE, session.displayedMode(item(), true))
        assertEquals(null, session.displayedMode(item(), false))
        assertEquals(VideoQuality.ORIGINAL, session.displayedMode(item(forceOriginal = true), true))
        assertEquals(null, session.selected)
        session.select(VideoQuality.AUTO)
        session.markNativeFailed("clip")
        assertEquals(VideoQuality.AUTO, session.displayedMode(item(), true))
    }

    @Test
    fun explicitModesUseActualOriginalAndConfiguredLiveWithBoundedFallback() {
        val session = VideoQualitySession()
        session.select(VideoQuality.ORIGINAL)
        assertEquals(listOf("original"), session.sources(item(), true).map { it.url })
        assertFalse(session.allowsLivePreload(item(), true))
        session.select(VideoQuality.LIVE)
        assertEquals(listOf("live", "server"), session.sources(item(forceOriginal = true), false).map { it.url })
        assertTrue(session.allowsLivePreload(item(forceOriginal = true), false))
    }

    @Test
    fun autoRemembersFailedNativeClipWithoutDisablingOtherClips() {
        val session = VideoQualitySession()
        session.select(VideoQuality.AUTO)
        assertEquals(listOf("original", "live", "server"), session.sources(item(), true).map { it.url })
        assertFalse(session.allowsLivePreload(item(), true))
        session.markNativeFailed("clip")
        assertEquals(listOf("live", "server"), session.sources(item(), true).map { it.url })
        assertEquals(listOf("original", "live", "server"), session.sources(item("other"), true).map { it.url })
        session.select(VideoQuality.ORIGINAL)
        assertEquals(listOf("original"), session.sources(item(), true).map { it.url })
    }
}
