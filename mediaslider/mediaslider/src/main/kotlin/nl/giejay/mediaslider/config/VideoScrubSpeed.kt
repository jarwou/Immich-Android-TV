package nl.giejay.mediaslider.config

/** Held remote scrubbing is intentionally independent of the selected playback speed. */
enum class VideoScrubSpeed(val percent: Int) {
    QUARTER(25),
    HALF(50),
    NORMAL(100),
    DOUBLE(200),
    QUADRUPLE(400);

    companion object {
        fun fromPercent(percent: Int): VideoScrubSpeed =
            entries.firstOrNull { it.percent == percent } ?: DOUBLE
    }
}
