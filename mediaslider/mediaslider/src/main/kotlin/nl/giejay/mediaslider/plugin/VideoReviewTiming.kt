package nl.giejay.mediaslider.plugin

import java.util.Locale

internal const val VIDEO_SEEK_STEP_MS = 500L
private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val MILLIS_PER_TENTH = 100L
private const val TENTHS_PER_SECOND = 10L
private const val NORMAL_SPEED = 1f
private const val HALF_SPEED = 0.5f
private const val QUARTER_SPEED = 0.25f

/** Shared time and speed semantics for TV buttons and the seek bar. */
internal enum class VideoReviewSpeed(val multiplier: Float) {
    NORMAL(NORMAL_SPEED),
    HALF(HALF_SPEED),
    QUARTER(QUARTER_SPEED);

    fun next(): VideoReviewSpeed = entries[(ordinal + 1) % entries.size]

    companion object {
        fun from(multiplier: Float): VideoReviewSpeed =
            entries.firstOrNull { it.multiplier == multiplier } ?: NORMAL
    }
}

internal fun videoSeekTick(positionMs: Long): Int =
    (positionMs.coerceAtLeast(0L) / VIDEO_SEEK_STEP_MS).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

internal fun videoSeekMax(durationMs: Long): Int =
    videoSeekTick(durationMs.coerceAtMost(Long.MAX_VALUE - VIDEO_SEEK_STEP_MS) + VIDEO_SEEK_STEP_MS - 1)
        .coerceAtLeast(1)

internal fun videoSeekPosition(tick: Int, durationMs: Long): Long =
    (tick.toLong().coerceAtLeast(0L) * VIDEO_SEEK_STEP_MS).coerceAtMost(durationMs.coerceAtLeast(0L))

internal fun formatReviewTime(ms: Long, locale: Locale = Locale.getDefault()): String {
    val position = ms.coerceAtLeast(0L)
    val seconds = position / MILLIS_PER_SECOND
    return String.format(
        locale,
        "%d:%02d.%d",
        seconds / SECONDS_PER_MINUTE,
        seconds % SECONDS_PER_MINUTE,
        position / MILLIS_PER_TENTH % TENTHS_PER_SECOND,
    )
}
