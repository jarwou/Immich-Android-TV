package nl.giejay.mediaslider.view

import kotlin.math.abs

private const val MAX_CHANNEL = 255.0
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val CHANNEL_MASK = 255
private const val RGB_CHANNELS = 3
private const val MIN_ASYMMETRY = 0.14
private const val MAX_MATCH_ERROR = 0.09
private const val MIN_ERROR_MARGIN = 0.12
private const val MAX_RELATIVE_ERROR = 0.45

internal enum class LandscapeFrameMatch { UPRIGHT, INVERTED, INCONCLUSIVE }

internal data class LandscapeFrameEvidence(
    val match: LandscapeFrameMatch,
    val asymmetry: Double,
    val uprightError: Double,
    val invertedError: Double,
    val gradientMatch: LandscapeFrameMatch? = null,
)

/** A close match in either direction is evidence. A black, ambiguous or unrelated frame
 * is inconclusive, not proof that the video is already upright.
 */
internal fun compareLandscapeFrames(reference: IntArray, decoded: IntArray): LandscapeFrameEvidence? {
    if (reference.isEmpty() || reference.size != decoded.size) return null
    val asymmetry = reference.meanPixelError(reference, inverted = true)
    val upright = reference.meanPixelError(decoded, inverted = false)
    val inverted = reference.meanPixelError(decoded, inverted = true)
    val match = when {
        asymmetry < MIN_ASYMMETRY -> LandscapeFrameMatch.INCONCLUSIVE
        inverted.isConfidentComparedWith(upright) -> LandscapeFrameMatch.INVERTED
        upright.isConfidentComparedWith(inverted) -> LandscapeFrameMatch.UPRIGHT
        else -> LandscapeFrameMatch.INCONCLUSIVE
    }
    val gradientMatch = if (match == LandscapeFrameMatch.INCONCLUSIVE) {
        compareLandscapeLumaGradients(reference, decoded)
    } else {
        null
    }
    return LandscapeFrameEvidence(gradientMatch ?: match, asymmetry, upright, inverted, gradientMatch)
}

private fun Double.isConfidentComparedWith(other: Double): Boolean =
    this <= MAX_MATCH_ERROR && other - this >= MIN_ERROR_MARGIN && this <= other * MAX_RELATIVE_ERROR

private fun IntArray.meanPixelError(other: IntArray, inverted: Boolean): Double =
    indices.sumOf { index ->
        rgbDistance(this[index], other[if (inverted) lastIndex - index else index])
    } / (size * RGB_CHANNELS * MAX_CHANNEL)

private fun rgbDistance(first: Int, second: Int): Int =
    abs(channel(first, RED_SHIFT) - channel(second, RED_SHIFT)) +
        abs(channel(first, GREEN_SHIFT) - channel(second, GREEN_SHIFT)) +
        abs(channel(first, 0) - channel(second, 0))

private fun channel(pixel: Int, shift: Int): Int = (pixel shr shift) and CHANNEL_MASK
