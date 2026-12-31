package nl.giejay.mediaslider.plugin

import nl.giejay.mediaslider.config.VideoScrubSpeed

private const val END_MARGIN_MS = 100L
private const val PERCENT_SCALE = 100L

/** Fixed-rate target motion based on elapsed time, not key repeats or decoder feedback. */
internal class VideoScrubMotion(
    startMs: Long,
    durationMs: Long,
    private val forward: Boolean,
    private val speed: VideoScrubSpeed,
) {
    private val start = startMs.coerceIn(0L, durationMs)
    // Do not seek to EOS, which can advance the slideshow.
    private val lastPosition = maxOf(start, durationMs - END_MARGIN_MS)
    var targetMs: Long = start
        private set
    var hasMoved = false
        private set

    /** Elapsed milliseconds since the hold began. Null means no additional seek is needed. */
    fun advance(elapsedMs: Long): Long? {
        val distance = elapsedMs.coerceAtLeast(0L) * speed.percent / PERCENT_SCALE
        val next = if (forward) {
            (start + distance).coerceAtMost(lastPosition)
        } else {
            (start - distance).coerceAtLeast(0L)
        }
        if (next == targetMs) return null
        targetMs = next
        hasMoved = true
        return next
    }
}
