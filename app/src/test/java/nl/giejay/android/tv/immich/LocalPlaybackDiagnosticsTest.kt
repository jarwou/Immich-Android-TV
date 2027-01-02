package nl.giejay.android.tv.immich

import android.util.Log
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalPlaybackDiagnosticsTest {
    @Test
    fun optimizedTestsRetainFirstFrameAndRotationEvidence() {
        listOf("VideoPlaybackSource", "SlideshowPreload", "VideoStartup", "LandscapeRotation").forEach { tag ->
            assertThat(isLocalPlaybackDiagnosticLog(tag, Log.DEBUG)).isTrue()
        }
    }

    @Test
    fun unrelatedDebugLogsStayQuietButWarningsAreRetained() {
        assertThat(isLocalPlaybackDiagnosticLog("Unrelated", Log.DEBUG)).isFalse()
        assertThat(isLocalPlaybackDiagnosticLog(null, Log.DEBUG)).isFalse()
        assertThat(isLocalPlaybackDiagnosticLog("Unrelated", Log.WARN)).isTrue()
        assertThat(isLocalPlaybackDiagnosticLog(null, Log.ERROR)).isTrue()
    }
}
