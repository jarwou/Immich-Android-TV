package nl.giejay.mediaslider.view

import kotlin.math.abs

private const val MAX_CHANNEL = 255.0
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val CHANNEL_MASK = 255
private const val RGB_CHANNELS = 3
private const val MIN_ASYMMETRY = 0.14
private const val MAX_INVERTED_ERROR = 0.09
private const val MIN_ERROR_MARGIN = 0.12
private const val MAX_RELATIVE_ERROR = 0.45

/** A deliberately conservative comparison: only a close match after 180 degrees is evidence.
 * Similar dimensions, an ambiguous scene or a radically different thumbnail prove nothing.
 * Both arrays contain the same tiny, tightly packed RGB grid, without UI overlays.
 */
internal fun confirmsInvertedLandscape(reference: IntArray, decoded: IntArray): Boolean {
    if (reference.isEmpty() || reference.size != decoded.size) return false
    val asymmetry = reference.meanPixelError(reference, inverted = true)
    val upright = reference.meanPixelError(decoded, inverted = false)
    val inverted = reference.meanPixelError(decoded, inverted = true)
    return asymmetry >= MIN_ASYMMETRY && inverted <= MAX_INVERTED_ERROR &&
        upright - inverted >= MIN_ERROR_MARGIN && inverted <= upright * MAX_RELATIVE_ERROR
}

private fun IntArray.meanPixelError(other: IntArray, inverted: Boolean): Double =
    indices.sumOf { index ->
        rgbDistance(this[index], other[if (inverted) lastIndex - index else index])
    } / (size * RGB_CHANNELS * MAX_CHANNEL)

private fun rgbDistance(first: Int, second: Int): Int =
    abs(channel(first, RED_SHIFT) - channel(second, RED_SHIFT)) +
        abs(channel(first, GREEN_SHIFT) - channel(second, GREEN_SHIFT)) +
        abs(channel(first, 0) - channel(second, 0))

private fun channel(pixel: Int, shift: Int): Int = (pixel shr shift) and CHANNEL_MASK
