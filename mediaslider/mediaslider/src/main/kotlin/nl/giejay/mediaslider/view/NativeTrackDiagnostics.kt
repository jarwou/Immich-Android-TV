package nl.giejay.mediaslider.view

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import timber.log.Timber

@OptIn(UnstableApi::class)
internal class NativeTrackDiagnostics : AnalyticsListener {
    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        Timber.tag("VideoPlaybackSource").d("Video decoder=%s initMs=%d", decoderName, initializationDurationMs)
    }
}

@OptIn(UnstableApi::class)
internal fun Tracks.hasUnsupportedNativeVideo(): Boolean {
    val video = groups.filter { it.type == C.TRACK_TYPE_VIDEO }
    if (video.isEmpty()) return false
    return video.none { group ->
        (0 until group.length).any { group.isTrackSupported(it, false) }
    }
}

@OptIn(UnstableApi::class)
internal fun Tracks.reportVideoCapabilities() {
    groups.filter { it.type == C.TRACK_TYPE_VIDEO }.forEach { group ->
        for (index in 0 until group.length) {
            val format = group.getTrackFormat(index)
            Timber.tag("VideoPlaybackSource").d(
                "Video track mime=%s codecs=%s size=%dx%d fps=%s supported=%s selected=%s",
                format.sampleMimeType, format.codecs, format.width, format.height, format.frameRate,
                group.isTrackSupported(index, false), group.isTrackSelected(index),
            )
        }
    }
}
