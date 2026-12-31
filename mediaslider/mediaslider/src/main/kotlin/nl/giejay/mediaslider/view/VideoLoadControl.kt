package nl.giejay.mediaslider.view

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

// At most two live buffers are active (the visible clip and its adjacent clip).
// Reserve at least half of the Java heap for the rest of the app, as upstream does.
private const val LIVE_HEAP_SHARE = 4L

internal fun liveTargetBufferBytes(maxHeapBytes: Long, requestedBytes: Int?): Int {
    val heapLimit = (maxHeapBytes / LIVE_HEAP_SHARE).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    return minOf(requestedBytes ?: heapLimit, heapLimit)
}

/**
 * Keep upstream's heap-bounded large-original playback; apply a separate bounded policy to
 * Immich HLS so startup, rebuffer recovery, and short backwards seeks retain their timings.
 */
@OptIn(UnstableApi::class)
internal fun videoLoadControl(
    preferLiveVideo: Boolean,
    hasLiveVideo: Boolean,
    useLargeVideoBuffer: Boolean,
): DefaultLoadControl {
    if (!preferLiveVideo || !hasLiveVideo) {
        return if (useLargeVideoBuffer) largeVideoLoadControl() else DefaultLoadControl()
    }
    val policy = requireNotNull(VideoBufferPolicy.forVideo(preferLiveVideo, hasLiveVideo, useLargeVideoBuffer))
    return DefaultLoadControl.Builder()
        .setBufferDurationsMs(policy.minMs, policy.maxMs, policy.startMs, policy.rebufferMs)
        .setTargetBufferBytes(liveTargetBufferBytes(Runtime.getRuntime().maxMemory(), policy.targetBytes))
        .setPrioritizeTimeOverSizeThresholds(false)
        .setBackBuffer(policy.backBufferMs, policy.backBufferMs > 0)
        .build()
}
