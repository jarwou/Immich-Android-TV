package nl.giejay.android.tv.immich.slider

import nl.giejay.mediaslider.view.MediaSliderView
import nl.giejay.mediaslider.view.SlideshowDirection

private data class ReviewPlayback(val wasPlaying: Boolean, val direction: SlideshowDirection?)

/** Manages review-only playback suspension and returns focus to the album action. */
internal class ReviewAlbumSession(
    private val slider: MediaSliderView,
    private val viewModel: ReviewAlbumViewModel,
    private val onSaved: (String) -> Unit,
    private val onReturnToControls: () -> Unit,
) {
    private var playback: ReviewPlayback? = null
    private var afterClose: (() -> Unit)? = null

    fun open(assetId: String) {
        if (viewModel.uiState.value.isOpen) return
        val direction = slider.runningDirection()
        if (direction != null) slider.toggleSlideshow(false)
        playback = ReviewPlayback(slider.pauseVideoForReview(), direction)
        viewModel.open(assetId)
    }

    fun cancel() {
        if (viewModel.uiState.value.isSaving) return
        val restore = playback
        close {
            if (restore?.wasPlaying == true) slider.resumeVideoAfterReview()
            restore?.direction?.let { if (!slider.isSlideshowPlaying()) slider.toggleSlideshow(false, it) }
            onReturnToControls()
        }
    }

    fun finish(assetId: String, albumName: String) {
        close {
            onSaved(albumName)
            onReturnToControls()
            slider.advanceAfterReview(assetId)
        }
    }

    /** Execute only after the Compose overlay has left the focus hierarchy. */
    fun onOverlayClosed() {
        val action = afterClose ?: return
        afterClose = null
        action()
    }

    fun dispose() {
        afterClose = null
        playback = null
        viewModel.close()
    }

    private fun close(action: () -> Unit) {
        playback = null
        afterClose = action
        viewModel.close()
    }
}
