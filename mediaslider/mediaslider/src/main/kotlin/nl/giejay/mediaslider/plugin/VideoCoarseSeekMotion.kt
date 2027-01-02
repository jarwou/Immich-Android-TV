package nl.giejay.mediaslider.plugin

private const val MIN_TAP_MS = 5_000L
private const val MAX_TAP_MS = 120_000L
private const val TAP_FRACTION = 20L
private const val FULL_CLIP_HOLD_MS = 10_000L
private const val COARSE_END_MARGIN_MS = 100L

/** Coarse navigation is independent of playback speed and fine scrub speed. */
internal class VideoCoarseSeekMotion(
    startMs: Long,
    private val durationMs: Long,
    private val forward: Boolean,
) {
    private val start = startMs.coerceIn(0L, durationMs)
    private val end = maxOf(start, durationMs - COARSE_END_MARGIN_MS)
    private val tapDistance = (durationMs / TAP_FRACTION).coerceIn(MIN_TAP_MS, MAX_TAP_MS)
    var targetMs = start
        private set
    val hasMoved: Boolean get() = targetMs != start

    fun tapTarget(): Long = targetForDistance(tapDistance)

    /** Update only the timeline while held; the player seeks once on release. */
    fun advance(elapsedMs: Long) {
        val fraction = elapsedMs.coerceIn(0L, FULL_CLIP_HOLD_MS).toDouble() / FULL_CLIP_HOLD_MS
        targetMs = targetForDistance(maxOf(tapDistance, (durationMs * fraction).toLong()))
    }

    private fun targetForDistance(distance: Long): Long =
        if (forward) start + distance.coerceAtMost(end - start) else start - distance.coerceAtMost(start)
}
