package nl.giejay.mediaslider.view

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPlaybackIntentTest {
    @Test
    fun bufferingOrPreparingVideoCanBePausedBeforeTheFirstFrame() {
        assertTrue(hasVideoPlaybackIntent(true, Player.STATE_IDLE, false))
        assertTrue(hasVideoPlaybackIntent(true, Player.STATE_BUFFERING, false))
        assertTrue(hasVideoPlaybackIntent(true, Player.STATE_READY, false))
    }

    @Test
    fun pausedVideoCanBeResumedEvenWhileBuffering() {
        assertFalse(hasVideoPlaybackIntent(false, Player.STATE_BUFFERING, false))
        assertFalse(hasVideoPlaybackIntent(false, Player.STATE_READY, false))
    }

    @Test
    fun endedOrFailedVideoDoesNotAdvertiseAnActivePauseAction() {
        assertFalse(hasVideoPlaybackIntent(true, Player.STATE_ENDED, false))
        assertFalse(hasVideoPlaybackIntent(true, Player.STATE_IDLE, true))
    }
}
