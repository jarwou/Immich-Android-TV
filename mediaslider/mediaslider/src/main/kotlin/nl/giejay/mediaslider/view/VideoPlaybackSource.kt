package nl.giejay.mediaslider.view

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import nl.giejay.mediaslider.config.PlaybackConfig
import nl.giejay.mediaslider.config.VideoQuality
import nl.giejay.mediaslider.config.VideoQualitySession
import nl.giejay.mediaslider.config.VideoSource
import nl.giejay.mediaslider.config.VideoSourceKind
import nl.giejay.mediaslider.model.SliderItem
import timber.log.Timber

private const val LIVE_LOG_TAG = "VideoPlaybackSource"

/** Owns source selection and bounded fallbacks, never two active players for one page. */
internal class VideoPlaybackSource {
    private data class Playback(
        val itemId: String,
        val quality: VideoQualitySession,
        val factory: DefaultHttpDataSource.Factory,
        val player: ExoPlayer,
    )
    private var playback: Playback? = null
    private var remaining: List<VideoSource> = emptyList()
    private var source: VideoSource? = null
    private var liveVideoFailed = false
    private var firstFrameStartMs: Long? = null
    var preparedMode: VideoQuality? = null
        private set
    val isLive: Boolean get() = source?.kind == VideoSourceKind.LIVE
    val isAutoNative: Boolean get() = preparedMode == VideoQuality.AUTO && source?.kind == VideoSourceKind.ORIGINAL
    val canFallback: Boolean get() = remaining.isNotEmpty()

    @OptIn(UnstableApi::class)
    fun prepare(
        item: SliderItem,
        config: PlaybackConfig,
        factory: DefaultHttpDataSource.Factory,
        player: ExoPlayer,
        quality: VideoQualitySession,
    ) {
        if (quality.selected == VideoQuality.LIVE && preparedMode != VideoQuality.LIVE) liveVideoFailed = false
        clear()
        playback = Playback(item.id, quality, factory, player)
        preparedMode = quality.selected
        remaining = quality.sources(item, config.preferLiveVideo)
            .filterNot { it.kind == VideoSourceKind.LIVE && liveVideoFailed }
        prepareNext(0L)
    }

    @OptIn(UnstableApi::class)
    private fun prepareNext(position: Long) {
        val session = playback ?: return
        val next = remaining.firstOrNull() ?: return
        remaining = remaining.drop(1)
        source = next
        firstFrameStartMs = SystemClock.elapsedRealtime()
        Timber.tag(LIVE_LOG_TAG).d(if (isLive) "Preparing live video stream" else "Preparing direct video")
        Timber.tag(LIVE_LOG_TAG).d("Source route=%s selection=%s", next.kind, preparedMode)
        MediaSliderView.prepareMedia(next.url, session.player, session.factory, liveVideo = isLive)
        if (position > 0L) session.player.seekTo(position)
    }

    @OptIn(UnstableApi::class)
    fun tryFallback(error: PlaybackException?, reason: String, beforeFallback: () -> Unit): Boolean {
        val session = playback
        if (session == null || remaining.isEmpty()) return false
        if (isAutoNative) session.quality.markNativeFailed(session.itemId)
        if (isLive) {
            liveVideoFailed = true
            val cause = error?.cause
            val responseCode = (cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            Timber.tag(LIVE_LOG_TAG).w(
                "Live video stream failed; falling back to normal playback (%s, cause=%s, HTTP=%s)",
                reason, cause?.javaClass?.simpleName, responseCode,
            )
        } else {
            Timber.tag(LIVE_LOG_TAG).w("Auto native fallback: %s", reason)
        }
        val position = session.player.currentPosition.coerceAtLeast(0L)
        beforeFallback()
        session.player.stop()
        session.player.clearMediaItems()
        prepareNext(position)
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
        firstFrameStartMs?.let {
            val path = if (isLive) "Live" else "Direct"
            Timber.tag(LIVE_LOG_TAG).d("%s first frame in %d ms", path, SystemClock.elapsedRealtime() - it)
        }
        firstFrameStartMs = null
    }

    fun clear() {
        playback = null
        remaining = emptyList()
        source = null
        firstFrameStartMs = null
        preparedMode = null
    }
}
