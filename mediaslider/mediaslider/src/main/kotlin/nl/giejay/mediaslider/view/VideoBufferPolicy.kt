package nl.giejay.mediaslider.view

private const val LARGE_MIN_MS = 10_000
private const val LARGE_MAX_MS = 300_000
private const val LIVE_MIN_MS = 16_000
private const val LIVE_MAX_MS = 30_000
private const val START_MS = 4_000
private const val LIVE_REBUFFER_MS = 2_000
internal const val LIVE_BACK_BUFFER_MS = 8_000
private const val LIVE_TARGET_BYTES = 32 * 1024 * 1024

/**
 * Immich advertises a complete VOD playlist before its two-second segments exist.
 * Waiting for more than one segment makes on-demand delivery less prone to starving playback.
 * A brief back buffer also avoids fetching the same segments during short backwards scrubs.
 */
internal data class VideoBufferPolicy(
    val minMs: Int,
    val maxMs: Int,
    val startMs: Int,
    val rebufferMs: Int,
    val backBufferMs: Int,
    val targetBytes: Int?,
) {
    companion object {
        /** Null preserves Media3 defaults for ordinary playback. */
        fun forVideo(preferLiveVideo: Boolean, hasLiveUrl: Boolean, largeBuffer: Boolean): VideoBufferPolicy? =
            when {
                preferLiveVideo && hasLiveUrl -> VideoBufferPolicy(
                    minMs = LIVE_MIN_MS,
                    maxMs = if (largeBuffer) LARGE_MAX_MS else LIVE_MAX_MS,
                    startMs = START_MS,
                    rebufferMs = LIVE_REBUFFER_MS,
                    backBufferMs = LIVE_BACK_BUFFER_MS,
                    targetBytes = if (largeBuffer) null else LIVE_TARGET_BYTES,
                )
                largeBuffer -> VideoBufferPolicy(
                    minMs = LARGE_MIN_MS,
                    maxMs = LARGE_MAX_MS,
                    startMs = START_MS,
                    rebufferMs = START_MS,
                    backBufferMs = 0,
                    targetBytes = null,
                )
                else -> null
            }
    }
}
