package nl.giejay.mediaslider.plugin

private const val PRECISE_TICKS = 3
private const val MEDIUM_TICKS = 7
private const val NORMAL_MEDIUM_STEP_MS = 1_000L
private const val NORMAL_FAST_STEP_MS = 2_000L
private const val SLOW_MEDIUM_STEP_MS = 500L
private const val SLOW_FAST_STEP_MS = 1_000L
private const val END_MARGIN_MS = 100L

/** Tracks the intended position independently of the decoder's potentially delayed preview. */
internal class VideoScrubMotion(
    startMs: Long,
    durationMs: Long,
    private val forward: Boolean,
    private val speed: VideoReviewSpeed,
) {
    // Keep a held gesture inside the clip; seeking to EOS can advance a running slideshow.
    private val lastPosition = (durationMs - END_MARGIN_MS).coerceAtLeast(0L)
    var targetMs: Long = startMs.coerceIn(0L, durationMs)
        private set
    private var ticks = 0
    var hasMoved = false
        private set

    /** Null means the boundary was reached, so do not enqueue another identical seek. */
    fun advance(): Long? {
        val step = stepForTick()
        if (ticks < MEDIUM_TICKS) ticks++
        val next = if (forward) {
            (targetMs + step).coerceAtMost(maxOf(targetMs, lastPosition))
        } else {
            (targetMs - step).coerceAtLeast(0L)
        }
        if (next == targetMs) return null
        targetMs = next
        hasMoved = true
        return next
    }

    private fun stepForTick(): Long = when {
        ticks < PRECISE_TICKS -> speed.seekStepMs
        ticks < MEDIUM_TICKS && speed == VideoReviewSpeed.NORMAL -> NORMAL_MEDIUM_STEP_MS
        ticks < MEDIUM_TICKS -> SLOW_MEDIUM_STEP_MS
        speed == VideoReviewSpeed.NORMAL -> NORMAL_FAST_STEP_MS
        else -> SLOW_FAST_STEP_MS
    }
}
