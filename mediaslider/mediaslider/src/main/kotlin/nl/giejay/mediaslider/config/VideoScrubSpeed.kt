package nl.giejay.mediaslider.config

private const val QUARTER_SPEED_PERCENT = 25
private const val HALF_SPEED_PERCENT = 50
private const val NORMAL_SPEED_PERCENT = 100
private const val DOUBLE_SPEED_PERCENT = 200
private const val QUADRUPLE_SPEED_PERCENT = 400

/** Held remote scrubbing is intentionally independent of the selected playback speed. */
enum class VideoScrubSpeed(val percent: Int) {
    QUARTER(QUARTER_SPEED_PERCENT),
    HALF(HALF_SPEED_PERCENT),
    NORMAL(NORMAL_SPEED_PERCENT),
    DOUBLE(DOUBLE_SPEED_PERCENT),
    QUADRUPLE(QUADRUPLE_SPEED_PERCENT);

    companion object {
        fun fromPercent(percent: Int): VideoScrubSpeed =
            entries.firstOrNull { it.percent == percent } ?: DOUBLE
    }
}
