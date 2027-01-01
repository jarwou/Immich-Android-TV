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

private const val HALF_TURN_DEGREES = 180

/** Owns the per-page surface and guarded live rotation, including delayed portrait metadata. */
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
    private var landscapeHalfTurn = false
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
            landscapeHalfTurn = false
            decodedSize = null
            applyManualTurn()
        } else {
            updateSurface(showOn)
            resolveRotation(showOn)
        }
    }

    fun onVideoSizeChanged(videoSize: VideoSize, showOn: (VideoSurface) -> Unit) {
        decodedSize = videoSize
        if (rotation == null && !landscapeHalfTurn) return
        if (!currentTracks.isEmpty) {
            updateSurface(showOn)
            resolveRotation(showOn)
        }
    }

    private fun updateSurface(showOn: (VideoSurface) -> Unit) {
        manualTurn = portraitTurn?.takeIf { currentTracks.mayBeMissingLivePortraitRotation(isLive(), decodedSize) }
        landscapeHalfTurn = landscapeHalfTurn && canProbeLandscape()
        val surface = if (landscapeHalfTurn) {
            VideoSurface.TEXTURE_VIEW
        } else {
            currentTracks.videoSurface(surfaceViewFailed, manualTurn)
        }
        showOn(surface)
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

    fun canProbeLandscape(): Boolean = rotation == null &&
        currentTracks.mayBeMissingLivePortraitRotation(isLive(), decodedSize)

    /** The preview comparison, not the unflagged dimensions, establishes the half turn. */
    fun confirmLandscapeHalfTurn(showOn: (VideoSurface) -> Unit): Boolean {
        if (!canProbeLandscape()) return false
        landscapeHalfTurn = true
        updateSurface(showOn)
        return true
    }

    private fun applyManualTurn() {
        val degrees = if (landscapeHalfTurn) HALF_TURN_DEGREES else manualTurn?.degrees ?: 0
        playerView()?.layoutForVideoTurn(surfaceContainer.width, surfaceContainer.height, degrees)
    }

    fun release() {
        scope.cancel()
        currentTracks = Tracks.EMPTY
        surfaceContainer.removeOnLayoutChangeListener(layoutListener)
    }
}
