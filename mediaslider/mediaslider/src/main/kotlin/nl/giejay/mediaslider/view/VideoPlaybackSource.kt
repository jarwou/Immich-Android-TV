package nl.giejay.mediaslider.view

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import nl.giejay.mediaslider.config.PlaybackConfig
import nl.giejay.mediaslider.model.SliderItem
import timber.log.Timber

private const val LIVE_LOG_TAG = "VideoPlaybackSource"

/** Owns the live stream selection and one-time fallback for a single video view. */
internal class VideoPlaybackSource {
    private var liveVideoFailed = false
    private var directPlaybackFallback: (() -> Unit)? = null
    private var liveFirstFrameStartMs: Long? = null
    val isLive: Boolean get() = directPlaybackFallback != null

    @OptIn(UnstableApi::class)
    fun prepare(
        item: SliderItem,
        config: PlaybackConfig,
        factory: DefaultHttpDataSource.Factory,
        player: ExoPlayer,
    ) {
        val directUrl = item.url ?: return
        val liveUrl = item.liveVideoUrl
        clear()
        if (config.preferLiveVideo && !liveVideoFailed && liveUrl != null) {
            directPlaybackFallback = {
                // Keep the current position when a live stream fails during playback.
                val position = player.currentPosition.coerceAtLeast(0L)
                MediaSliderView.prepareMedia(directUrl, player, factory)
                player.seekTo(position)
            }
            liveFirstFrameStartMs = SystemClock.elapsedRealtime()
            Timber.tag(LIVE_LOG_TAG).d("Preparing live video stream")
            MediaSliderView.prepareMedia(liveUrl, player, factory, liveVideo = true)
        } else {
            Timber.tag(LIVE_LOG_TAG).d("Preparing direct video")
            MediaSliderView.prepareMedia(directUrl, player, factory)
        }
    }

    @OptIn(UnstableApi::class)
    fun tryFallback(error: PlaybackException): Boolean {
        val fallback = directPlaybackFallback ?: return false
        clear()
        liveVideoFailed = true
        val cause = error.cause
        val responseCode = (cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        Timber.tag(LIVE_LOG_TAG).w(
            "Live video stream failed; falling back to normal playback (%s, cause=%s, HTTP=%s)",
            error.errorCodeName, cause?.javaClass?.simpleName, responseCode,
        )
        fallback()
        return true
    }

    fun onVideoSizeChanged(width: Int, height: Int) {
        val path = if (isLive) "Live" else "Direct"
        Timber.tag(LIVE_LOG_TAG).d("%s video size: %dx%d", path, width, height)
    }

    fun onPlaybackStateChanged(state: Int, positionMs: Long, bufferedMs: Long) {
        val path = if (isLive) "Live" else "Direct"
        Timber.tag(LIVE_LOG_TAG).d("%s state=%d positionMs=%d bufferedMs=%d", path, state, positionMs, bufferedMs)
    }

    fun onRenderedFirstFrame() {
        liveFirstFrameStartMs?.let {
            Timber.tag(LIVE_LOG_TAG).d("Live first frame in %d ms", SystemClock.elapsedRealtime() - it)
        }
        liveFirstFrameStartMs = null
    }

    fun clear() {
        directPlaybackFallback = null
        liveFirstFrameStartMs = null
    }
}
