package nl.giejay.mediaslider.view

import kotlin.math.sqrt

internal const val LANDSCAPE_PROBE_WIDTH = 32
internal const val LANDSCAPE_PROBE_HEIGHT = 18
private const val MIN_GRADIENT_RMS = 0.012
private const val MIN_CORRELATION = 0.80
private const val MIN_CORRELATION_MARGIN = 0.35
private const val MAX_SELF_CORRELATION = 0.55
private const val RED_WEIGHT = 0.2126
private const val GREEN_WEIGHT = 0.7152
private const val BLUE_WEIGHT = 0.0722
private const val CHANNEL_MAX = 255.0
private const val CHANNEL_MASK = 255
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

/**
 * Match signed local luminance changes rather than absolute colours. HDR tone mapping and
 * exposure changes can alter RGB values without changing where edges are or their direction.
 * Require strong, asymmetric structure in the actual decoded frame, never metadata alone.
 */
internal fun compareLandscapeLumaGradients(reference: IntArray, decoded: IntArray): LandscapeFrameMatch {
    if (reference.size != LANDSCAPE_PROBE_WIDTH * LANDSCAPE_PROBE_HEIGHT || decoded.size != reference.size) {
        return LandscapeFrameMatch.INCONCLUSIVE
    }
    return compareValidLandscapeLumaGradients(reference, decoded)
}

private fun compareValidLandscapeLumaGradients(reference: IntArray, decoded: IntArray): LandscapeFrameMatch {
    val edges = reference.lumaEdges()
    if (edges.correlation(reference.reversedArray().lumaEdges()) > MAX_SELF_CORRELATION) {
        return LandscapeFrameMatch.INCONCLUSIVE
    }
    val upright = edges.correlation(decoded.lumaEdges())
    val inverted = edges.correlation(decoded.reversedArray().lumaEdges())
    return when {
        inverted >= MIN_CORRELATION && inverted - upright >= MIN_CORRELATION_MARGIN ->
            LandscapeFrameMatch.INVERTED
        upright >= MIN_CORRELATION && upright - inverted >= MIN_CORRELATION_MARGIN ->
            LandscapeFrameMatch.UPRIGHT
        else -> LandscapeFrameMatch.INCONCLUSIVE
    }
}

private fun IntArray.lumaEdges(): DoubleArray {
    val luma = DoubleArray(size) { index ->
        val pixel = this[index]
        (RED_WEIGHT * ((pixel shr RED_SHIFT) and CHANNEL_MASK) +
            GREEN_WEIGHT * ((pixel shr GREEN_SHIFT) and CHANNEL_MASK) +
            BLUE_WEIGHT * (pixel and CHANNEL_MASK)) / CHANNEL_MAX
    }
    val horizontalEdges = (LANDSCAPE_PROBE_WIDTH - 1) * LANDSCAPE_PROBE_HEIGHT
    val verticalEdges = LANDSCAPE_PROBE_WIDTH * (LANDSCAPE_PROBE_HEIGHT - 1)
    val edges = DoubleArray(horizontalEdges + verticalEdges)
    var edge = 0
    for (row in 0 until LANDSCAPE_PROBE_HEIGHT) {
        for (column in 0 until LANDSCAPE_PROBE_WIDTH) {
            val index = row * LANDSCAPE_PROBE_WIDTH + column
            if (column < LANDSCAPE_PROBE_WIDTH - 1) edges[edge++] = luma[index + 1] - luma[index]
            if (row < LANDSCAPE_PROBE_HEIGHT - 1) edges[edge++] = luma[index + LANDSCAPE_PROBE_WIDTH] - luma[index]
        }
    }
    return edges
}

private fun DoubleArray.correlation(other: DoubleArray): Double {
    val energy = sumOf { it * it }
    val otherEnergy = other.sumOf { it * it }
    if (sqrt(energy / size) < MIN_GRADIENT_RMS || sqrt(otherEnergy / size) < MIN_GRADIENT_RMS) return 0.0
    return indices.sumOf { this[it] * other[it] } / sqrt(energy * otherEnergy)
}
