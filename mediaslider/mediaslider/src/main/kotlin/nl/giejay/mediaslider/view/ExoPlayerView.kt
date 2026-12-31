package nl.giejay.mediaslider.view

import android.content.Context
import android.view.LayoutInflater
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.bumptech.glide.Glide
import com.zeuskartik.mediaslider.R
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.model.LivePortraitRotation
import timber.log.Timber

/**
 * Fullscreen video surface + ExoPlayer. Transport controls live in [MediaSliderView]'s
 * shared details/transport overlay in the slider shell, not inside this view.
 *
 * While buffering until the first frame, a full-screen thumbnail covers the black surface
 * with a spinner on top (same idea as the timeline mosaic muted previews).
 *
 * The [VideoSurface] depends on how the stream is stored. A video that should be upright gets one
 * right away, others once the player has read the stream; it is replaced if the stream differs.
 *
 * @param orientation the asset's EXIF orientation
 * @param surfaceViewFailed whether playing this video on a `SurfaceView` already gave an error
 */
class ExoPlayerView(
    context: Context,
    private val orientation: Int,
    private val surfaceViewFailed: Boolean,
    livePortraitRotation: LivePortraitRotation? = null,
) : FrameLayout(context) {
    private val surfaceContainer: FrameLayout
    private val posterView: ImageView
    private val loadingView: ProgressBar
    private var player: ExoPlayer? = null

    private var playerView: PlayerView? = null
    internal val videoPlayback = VideoPlaybackSource()
    private val presentation: VideoPresentation

    /** What the video is drawn on, or null while only the unread stream can tell. */
    var videoSurface: VideoSurface? = null
        private set
    private var awaitingFirstFrame = false
    internal var playbackActive = false

    init {
        LayoutInflater.from(context).inflate(R.layout.video_item, this, true)
        surfaceContainer = findViewById(R.id.video_surface_container)
        posterView = findViewById(R.id.video_poster)
        loadingView = findViewById(R.id.video_loading)
        presentation = VideoPresentation(
            surfaceContainer = surfaceContainer,
            rotation = livePortraitRotation,
            surfaceViewFailed = surfaceViewFailed,
            isLive = { videoPlayback.isLive },
            playerView = { playerView },
        )
    }

    @OptIn(UnstableApi::class)
    fun setupPlayer(
        config: MediaSliderConfiguration,
        renderersFactory: NextRenderersFactory,
        listener: ExoPlayerListener,
        hasLiveVideo: Boolean = false,
        onPlayerError: (ExoPlayer, Exception) -> Boolean
    ) {
        player = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(
                videoLoadControl(config.playback.preferLiveVideo, hasLiveVideo, config.playback.useLargeVideoBuffer)
            )
            .build()
        if (!config.playback.isVideoSoundEnable) player?.volume = 0f
        initialVideoSurface(orientation, surfaceViewFailed)?.let { showOn(it, config) }

        player?.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                // Also called without tracks when the player is reset; the next stream decides then.
                presentation.onTracksChanged(tracks) { showOn(it, config) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // Spinner + poster only for the initial first-frame wait. Mid-stream
                // BUFFERING (seek/rebuffer) would otherwise flash the spinner constantly
                // during hold-scrub; PlayerView already has show_buffering="never".
                if (playbackState == Player.STATE_BUFFERING && awaitingFirstFrame) {
                    showPosterOverlay()
                } else if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    if (!awaitingFirstFrame) {
                        loadingView.visibility = View.GONE
                    }
                }
                if (playbackActive) {
                    player?.let {
                        videoPlayback.onPlaybackStateChanged(playbackState, it.currentPosition, it.bufferedPosition)
                    }
                    listener.onPlaybackStateChanged(playbackState)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (playbackActive) listener.onIsPlayingChanged(isPlaying)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoPlayback.onVideoSizeChanged(videoSize.width, videoSize.height)
                presentation.onVideoSizeChanged(videoSize) { showOn(it, config) }
            }

            override fun onRenderedFirstFrame() {
                videoPlayback.onRenderedFirstFrame()
                awaitingFirstFrame = false
                hidePosterOverlay()
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (!playbackActive) {
                    Timber.tag("SlideshowPreload").w("Offscreen video failed: %s", error.errorCodeName)
                    discardPreload()
                } else if (!videoPlayback.tryFallback(error)) {
                    player?.let { current ->
                        if (!onPlayerError(current, error)) listener.onPlayerError(error)
                    }
                }
            }
        })
    }

    private fun showOn(surface: VideoSurface, config: MediaSliderConfiguration) {
        if (surface == videoSurface) return
        videoSurface = surface
        val previousView = playerView
        val newView = LayoutInflater.from(context)
            .inflate(surface.playerLayout, surfaceContainer, false) as PlayerView
        if (config.playback.correctSwappedChroma) {
            (newView.videoSurfaceView as? TextureView)?.correctSwappedChroma()
        }
        surfaceContainer.addView(newView)
        player?.let { PlayerView.switchTargetView(it, previousView, newView) }
        surfaceContainer.removeView(previousView)
        playerView = newView
    }

    /**
     * Loads [thumbnailUrl] immediately and keeps it elevated until the first decoded frame.
     * Safe to call again when re-preparing or seeking back to the start of a page.
     */
    fun showLoadingPoster(thumbnailUrl: String?) {
        awaitingFirstFrame = true
        showPosterOverlay()
        if (thumbnailUrl.isNullOrBlank()) {
            posterView.setImageDrawable(null)
            return
        }
        Glide.with(posterView)
            .load(thumbnailUrl)
            .centerInside()
            .into(posterView)
    }

    fun clearPoster() {
        Glide.with(posterView).clear(posterView)
        posterView.setImageDrawable(null)
        hidePosterOverlay()
        awaitingFirstFrame = false
    }

    private fun showPosterOverlay() {
        posterView.visibility = View.VISIBLE
        loadingView.visibility = View.VISIBLE
        // Keep the poster above the surface while waiting for the first frame.
        posterView.elevation = 1f
        loadingView.elevation = 2f
    }

    private fun hidePosterOverlay() {
        posterView.visibility = View.GONE
        loadingView.visibility = View.GONE
    }

    fun releasePlayer() {
        playbackActive = false
        presentation.release()
        clearPoster()
        videoPlayback.clear()
        player?.release()
        player = null
    }

    fun getPlayer(): ExoPlayer? {
        return player
    }

    fun isReady(): Boolean {
        return player != null
    }
}
