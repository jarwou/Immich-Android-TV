package nl.giejay.mediaslider.view

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private const val MAX_SAMPLES = 4
private const val SAMPLE_TIMEOUT_MS = 350L
private const val RETRY_INTERVAL_MS = 80L

/**
 * First-frame callbacks can precede a readable SurfaceView buffer. A stalled PixelCopy
 * must not consume the whole orientation budget or preclude a later, decisive sample.
 * Only confident pixel evidence permits correction; the caller also bounds total time.
 */
internal suspend fun sampleLandscapeFrames(
    reference: IntArray,
    capture: suspend () -> IntArray?,
    onSample: (Int, LandscapeFrameEvidence?) -> Unit = { _, _ -> },
): LandscapeFrameMatch {
    repeat(MAX_SAMPLES) { attempt ->
        val evidence = withTimeoutOrNull(SAMPLE_TIMEOUT_MS) { capture() }
            ?.let { compareLandscapeFrames(reference, it) }
        onSample(attempt + 1, evidence)
        val match = evidence?.match ?: LandscapeFrameMatch.INCONCLUSIVE
        if (match != LandscapeFrameMatch.INCONCLUSIVE) return match
        if (attempt < MAX_SAMPLES - 1) delay(RETRY_INTERVAL_MS)
    }
    return LandscapeFrameMatch.INCONCLUSIVE
}
