package nl.giejay.mediaslider.plugin

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener

private const val TRACE_TAG = "VideoScrubPreview"
private const val NANOS_PER_MICROSECOND = 1_000L

private fun monotonicUs(): Long = System.nanoTime() / NANOS_PER_MICROSECOND

/**
 * Opt-in diagnostic for held scrubbing. The Media3 callback runs when a decoded frame is about
 * to be released to the surface, not when a seek is requested. Log only during the gesture and
 * only when the tag is explicitly enabled at DEBUG, so ordinary playback has no frame logging.
 */
@OptIn(UnstableApi::class)
internal class VideoScrubRenderTrace private constructor(private val player: ExoPlayer) {
    private val id = monotonicUs()
    private val listener = VideoFrameMetadataListener { presentationTimeUs, releaseTimeNs, _, _ ->
        Log.d(
            TRACE_TAG,
            "frame id=$id pts=$presentationTimeUs at=${monotonicUs()} release=${releaseTimeNs / NANOS_PER_MICROSECOND}",
        )
    }

    init {
        Log.d(TRACE_TAG, "begin id=$id")
        player.setVideoFrameMetadataListener(listener)
    }

    fun close() {
        Log.d(TRACE_TAG, "end id=$id at=${monotonicUs()}")
        if (!player.isReleased) player.clearVideoFrameMetadataListener(listener)
    }

    companion object {
        fun start(player: ExoPlayer): VideoScrubRenderTrace? =
            if (Log.isLoggable(TRACE_TAG, Log.DEBUG)) VideoScrubRenderTrace(player) else null
    }
}
