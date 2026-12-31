package nl.giejay.mediaslider.plugin

/**
 * Deduplicate frame-aligned targets within one hold. Media3 scrubbing mode owns the in-flight
 * seek and the latest queued seek, acknowledging each frame on the playback thread. Waiting
 * for Player.Listener.onRenderedFirstFrame as well can starve that queue: it is not a callback
 * for every output frame, especially when Media3 avoids resetting the codec.
 */
internal class VideoScrubPreviewTarget {
    private var lastTargetMs: Long? = null

    fun next(targetMs: Long): Long? {
        if (targetMs == lastTargetMs) return null
        lastTargetMs = targetMs
        return targetMs
    }
}
