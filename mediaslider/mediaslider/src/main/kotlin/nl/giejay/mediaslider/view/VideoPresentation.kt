package nl.giejay.mediaslider.view

import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import nl.giejay.mediaslider.model.LivePortraitRotation
import nl.giejay.mediaslider.model.PortraitQuarterTurn

/** Owns the per-page surface and missing portrait rotation decision, including delayed metadata. */
internal class VideoPresentation(
    private val surfaceContainer: FrameLayout,
    private val rotation: LivePortraitRotation?,
    private val surfaceViewFailed: Boolean,
    private val isLive: () -> Boolean,
    private val playerView: () -> PlayerView?,
) {
    private val scope = MainScope()
    private var rotationLookup: Job? = null
    private var portraitTurn = (rotation as? LivePortraitRotation.Known)?.turn
    private var manualTurn: PortraitQuarterTurn? = null
    private var decodedSize: VideoSize? = null
    private var currentTracks = Tracks.EMPTY
    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyManualTurn() }

    init {
        surfaceContainer.addOnLayoutChangeListener(layoutListener)
    }

    fun onTracksChanged(tracks: Tracks, showOn: (VideoSurface) -> Unit) {
        currentTracks = tracks
        if (tracks.isEmpty) {
            manualTurn = null
            decodedSize = null
            applyManualTurn()
        } else {
            updateSurface(showOn)
            resolveRotation(showOn)
        }
    }

    fun onVideoSizeChanged(videoSize: VideoSize, showOn: (VideoSurface) -> Unit) {
        if (rotation == null) return
        decodedSize = videoSize
        if (!currentTracks.isEmpty) {
            updateSurface(showOn)
            resolveRotation(showOn)
        }
    }

    private fun updateSurface(showOn: (VideoSurface) -> Unit) {
        manualTurn = portraitTurn?.takeIf { currentTracks.mayBeMissingLivePortraitRotation(isLive(), decodedSize) }
        showOn(currentTracks.videoSurface(surfaceViewFailed, manualTurn))
        applyManualTurn()
    }

    private fun resolveRotation(showOn: (VideoSurface) -> Unit) {
        val lookup = rotation as? LivePortraitRotation.Lookup ?: return
        if (rotationLookup == null && currentTracks.mayBeMissingLivePortraitRotation(isLive(), decodedSize)) {
            rotationLookup = scope.launch {
                portraitTurn = lookup.resolve()
                // Recheck the live source and selected track: fallback may have occurred during lookup.
                if (!currentTracks.isEmpty) updateSurface(showOn)
            }
        }
    }

    private fun applyManualTurn() {
        playerView()?.layoutForPortraitTurn(surfaceContainer.width, surfaceContainer.height, manualTurn)
    }

    fun release() {
        scope.cancel()
        currentTracks = Tracks.EMPTY
        surfaceContainer.removeOnLayoutChangeListener(layoutListener)
    }
}
