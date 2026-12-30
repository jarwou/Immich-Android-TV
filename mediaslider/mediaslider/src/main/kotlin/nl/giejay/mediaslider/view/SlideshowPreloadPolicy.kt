package nl.giejay.mediaslider.view

private const val END_BUFFER_TOLERANCE_MS = 250L

/** Never leap over a photo or wrap to an off-screen page; keep only one adjacent preload. */
internal fun adjacentPreloadIndex(index: Int, count: Int, direction: SlideshowDirection?): Int? =
    when (direction) {
        SlideshowDirection.FORWARD -> index + 1
        SlideshowDirection.BACKWARD -> index - 1
        null -> null
    }?.takeIf { it in 0 until count }

internal fun hasCompleteVideoBuffer(duration: Long, bufferedPosition: Long): Boolean =
    duration > 0 && bufferedPosition >= duration - END_BUFFER_TOLERANCE_MS

/** A retained player is useful for immediate replay only while its start can still be buffered. */
internal fun canRetainLiveClip(
    duration: Long,
    bufferedPosition: Long,
    position: Long,
    loading: Boolean,
): Boolean = !loading && hasCompleteVideoBuffer(duration, bufferedPosition) &&
    position in 0..LIVE_BACK_BUFFER_MS.toLong()
