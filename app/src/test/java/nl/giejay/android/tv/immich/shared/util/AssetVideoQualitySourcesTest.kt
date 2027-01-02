package nl.giejay.android.tv.immich.shared.util

import com.google.common.truth.Truth.assertThat
import nl.giejay.android.tv.immich.api.model.Asset
import nl.giejay.mediaslider.config.VideoQualitySources
import org.junit.Test

class AssetVideoQualitySourcesTest {
    @Test
    fun separatesTheOriginalFromLiveAndServerSelectedPlayback() {
        val asset = Asset(id = "fixture", type = "VIDEO")
        val host = "https://immich.example"
        assertThat(asset.qualitySources(host, "fixture-key")).isEqualTo(
            VideoQualitySources(
                "$host/api/assets/fixture/original?apiKey=fixture-key",
                "$host/api/assets/fixture/video/stream/main.m3u8",
                "$host/api/assets/fixture/video/playback?apiKey=fixture-key",
            ),
        )
    }

    @Test
    fun missingHostOrAssetDoesNotCreateInvalidSources() {
        val asset = Asset(id = "fixture", type = "VIDEO")
        assertThat(asset.qualitySources("", "fixture-key")).isNull()
        assertThat(asset.copy(id = "").qualitySources("https://immich.example", "fixture-key")).isNull()
    }
}
