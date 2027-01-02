package nl.giejay.mediaslider.view

import android.content.Context
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.SurfaceView
import android.view.TextureView
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.zeuskartik.mediaslider.R
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.config.PlaybackConfig
import nl.giejay.mediaslider.config.VideoQualitySession
import nl.giejay.mediaslider.model.LivePortraitRotation
import nl.giejay.mediaslider.model.SliderItem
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
    private val probeLiveLandscapeRotation: Boolean = false,
) : FrameLayout(context) {
    private val surfaceContainer: FrameLayout
    private val poster: VideoStartupPoster
    private var player: ExoPlayer? = null

    private var playerView: PlayerView? = null
    internal val videoPlayback = VideoPlaybackSource()
    private val presentation: VideoPresentation

    /** What the video is drawn on, or null while only the unread stream can tell. */
    var videoSurface: VideoSurface? = null
        private set
    private var awaitingFirstFrame = false
    private var renderedFrame = false
    private var selectionStartMs: Long? = null
    private val landscapeProbe = LiveLandscapeFrameProbe()
    private val nativeWatchdog = NativeStartupWatchdog()
    internal var playbackActive = false
        set(value) {
            if (field == value) return
            field = value
            selectionStartMs = if (value) SystemClock.elapsedRealtime() else null
            if (!value) landscapeProbe.cancelPending()
            updateNativeWatchdog()
        }

    init {
        LayoutInflater.from(context).inflate(R.layout.video_item, this, true)
        surfaceContainer = findViewById(R.id.video_surface_container)
        poster = VideoStartupPoster(findViewById(R.id.video_poster), findViewById(R.id.video_loading)) {
            selectionStartMs?.let {
                Timber.tag("VideoStartup").d("Selected visible poster in %d ms", SystemClock.elapsedRealtime() - it)
            }
        }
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

        player?.addAnalyticsListener(NativeTrackDiagnostics())
        player?.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                // Also called without tracks when the player is reset; the next stream decides then.
                if (tracks.isEmpty) resetFrameProbe()
                presentation.onTracksChanged(tracks) { showOn(it, config) }
                tracks.reportVideoCapabilities()
                if (videoPlayback.isAutoNative && tracks.hasUnsupportedNativeVideo()) {
                    post {
                        if (playbackActive && videoPlayback.isAutoNative && player?.currentTracks == tracks) {
                            fallback(config, null, "unsupported video track")
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // Spinner + poster only for the initial first-frame wait. Mid-stream
                // BUFFERING (seek/rebuffer) would otherwise flash the spinner constantly
                // during hold-scrub; PlayerView already has show_buffering="never".
                if (playbackState == Player.STATE_BUFFERING && awaitingFirstFrame) {
                    poster.show()
                } else if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    if (!awaitingFirstFrame) {
                        poster.hideSpinner()
                    }
                }
                if (playbackActive) {
                    player?.let {
                        videoPlayback.onPlaybackStateChanged(playbackState, it.currentPosition, it.bufferedPosition)
                    }
                    listener.onPlaybackStateChanged(playbackState)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updateNativeWatchdog()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (playbackActive) listener.onIsPlayingChanged(isPlaying)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoPlayback.onVideoSizeChanged(videoSize.width, videoSize.height)
                presentation.onVideoSizeChanged(videoSize) { showOn(it, config) }
            }

            override fun onRenderedFirstFrame() {
                nativeWatchdog.cancel()
                videoPlayback.onRenderedFirstFrame()
                renderedFrame = true
                awaitingFirstFrame = false
                if (playbackActive) finishFirstFrame(config) else if (!probeLiveLandscapeRotation) poster.hide()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!playbackActive) {
                    Timber.tag("SlideshowPreload").w("Offscreen video failed: %s", error.errorCodeName)
                    discardPreload()
                } else if (!fallback(config, error, error.errorCodeName)) {
                    player?.let { current ->
                        if (!onPlayerError(current, error)) listener.onPlayerError(error)
                    }
                }
            }
        })
    }

    /** Prepare the page and its own upright preview together, including offscreen preload. */
    @OptIn(UnstableApi::class)
    internal fun prepareVideo(
        item: SliderItem,
        config: PlaybackConfig,
        factory: DefaultHttpDataSource.Factory,
        quality: VideoQualitySession,
        position: Long = 0L,
    ) {
        val current = player ?: return
        nativeWatchdog.cancel()
        resetFrameProbe()
        awaitingFirstFrame = true
        if (poster.preview == null) poster.load(item.thumbnailUrl) else {
            poster.show()
            poster.reportIfVisible()
        }
        if (current.playbackState != Player.STATE_IDLE) {
            current.stop()
            current.clearMediaItems()
        }
        videoPlayback.prepare(item, config, factory, current, quality)
        if (position > 0L) current.seekTo(position)
        updateNativeWatchdog()
    }

    internal fun restartSelectionTiming() {
        selectionStartMs = SystemClock.elapsedRealtime()
    }

    private fun fallback(config: MediaSliderConfiguration, error: PlaybackException?, reason: String): Boolean {
        return videoPlayback.tryFallback(error, reason) {
            nativeWatchdog.cancel()
            presentation.onTracksChanged(Tracks.EMPTY) { showOn(it, config) }
            resetFrameProbe()
            awaitingFirstFrame = true
            poster.show()
        }
    }

    private fun updateNativeWatchdog() {
        val waiting = playbackActive && videoPlayback.isAutoNative && videoPlayback.canFallback &&
            !renderedFrame && player?.playWhenReady == true
        nativeWatchdog.update(waiting) {
            if (playbackActive && videoPlayback.isAutoNative && !renderedFrame && player?.playWhenReady == true) {
                videoPlayback.tryFallback(null, "no rendered native frame") {
                    resetFrameProbe()
                    awaitingFirstFrame = true
                    poster.show()
                }
            }
        }
    }

    /** An offscreen first frame may have arrived before the page becomes visible. */
    internal fun onActivated(config: MediaSliderConfiguration) {
        poster.reportIfVisible()
        updateNativeWatchdog()
        if (renderedFrame) finishFirstFrame(config)
    }

    @OptIn(UnstableApi::class)
    private fun finishFirstFrame(config: MediaSliderConfiguration) {
        // A duplicate first-frame event must not interrupt the pending orientation decision.
        if (landscapeProbe.isChecking) return
        val surface = playerView?.videoSurfaceView as? SurfaceView
        if (probeLiveLandscapeRotation && presentation.canProbeLandscape() && surface != null) {
            // Never cover a decoded frame with a still-empty poster while waiting for its pixels.
            if (poster.preview == null) revealRenderedFrame()
            val started = landscapeProbe.check(surface, { poster.preview }) { inverted ->
                if (inverted && playbackActive && presentation.canProbeLandscape()) {
                    renderedFrame = false
                    awaitingFirstFrame = true
                    poster.show()
                    presentation.confirmLandscapeHalfTurn { showOn(it, config) }
                } else {
                    revealRenderedFrame()
                }
            }
            if (started) return
        }
        revealRenderedFrame()
    }

    private fun revealRenderedFrame() {
        poster.hide()
        selectionStartMs?.let {
            Timber.tag("VideoStartup").d("Selected visible decoded frame in %d ms", SystemClock.elapsedRealtime() - it)
        }
        selectionStartMs = null
    }

    private fun resetFrameProbe() {
        landscapeProbe.reset()
        renderedFrame = false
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

    internal fun clearPoster() {
        resetFrameProbe()
        poster.clear()
        awaitingFirstFrame = false
    }

    fun releasePlayer() {
        playbackActive = false
        presentation.release()
        clearPoster()
        landscapeProbe.release()
        nativeWatchdog.release()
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
