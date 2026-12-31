package nl.giejay.mediaslider.plugin

import kotlin.math.ceil
import kotlin.math.roundToLong

private const val DEFAULT_FRAME_RATE = 30f
private const val MAX_FRAME_RATE = 240f
private const val MIN_FRAME_RATE = 1f
private const val MS_PER_SECOND = 1_000.0
private const val FRAME_MIDPOINT = 0.5

/**
 * Target the interval immediately before the desired presentation timestamp:
 * EXACT seeks decode the first sample at or after that position. Mid-interval targets avoid
 * rounding 29.97/59.94 fps timestamps past the intended frame on millisecond-based players.
 * This is cadence-based, not an index of the original variable-frame-rate clip.
 */
internal class VideoFrameStep(reportedFrameRate: Float) {
    private val frameRate = reportedFrameRate.takeIf { it in MIN_FRAME_RATE..MAX_FRAME_RATE } ?: DEFAULT_FRAME_RATE
    private val frameDurationMs = MS_PER_SECOND / frameRate

    fun target(positionMs: Long, durationMs: Long, forward: Boolean): Long {
        if (durationMs <= 0L) return 0L
        val currentFrame = ceil(positionMs.coerceIn(0L, durationMs) / frameDurationMs).toLong()
        val lastFrame = (ceil(durationMs / frameDurationMs).toLong() - 1).coerceAtLeast(0L)
        val desiredFrame = (currentFrame + if (forward) 1 else -1).coerceIn(0L, lastFrame)
        return seekTime(desiredFrame, durationMs)
    }

    /** Different positions within one frame must not restart its decoder work. */
    fun previewTarget(positionMs: Long, durationMs: Long): Long {
        if (durationMs <= 0L) return 0L
        val lastFrame = (ceil(durationMs / frameDurationMs).toLong() - 1).coerceAtLeast(0L)
        val frame = ceil(positionMs.coerceIn(0L, durationMs) / frameDurationMs).toLong()
        return seekTime(frame.coerceIn(0L, lastFrame), durationMs)
    }

    private fun seekTime(frame: Long, durationMs: Long): Long =
        ((frame - FRAME_MIDPOINT) * frameDurationMs).roundToLong().coerceIn(0L, durationMs - 1)
}
