package nl.giejay.mediaslider.view

import android.os.SystemClock
import timber.log.Timber

/** Tracks genuine frames separately from the visible preview and clip-selection timing. */
internal class VideoStartupFrames(
    private val resetProbe: () -> Unit,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    var renderedFrame = false
    private var selectionStartMs: Long? = null

    fun setActive(active: Boolean) {
        selectionStartMs = if (active) now() else null
    }

    fun restartTiming() {
        setActive(true)
    }

    fun reportPoster() {
        selectionStartMs?.let {
            Timber.tag("VideoStartup").d("Selected visible poster in %d ms", now() - it)
        }
    }

    fun reveal(poster: VideoStartupPoster) {
        poster.hide()
        selectionStartMs?.let {
            Timber.tag("VideoStartup").d("Selected visible decoded frame in %d ms", now() - it)
        }
        selectionStartMs = null
    }

    fun reset() {
        resetProbe()
        renderedFrame = false
    }
}
