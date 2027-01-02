package nl.giejay.mediaslider.model

private const val QUARTER_TURN_DEGREES = 90

/** Display rotation of a portrait video stored sideways, in Android's clockwise convention. */
enum class PortraitQuarterTurn(val degrees: Int) {
    CLOCKWISE(QUARTER_TURN_DEGREES),
    COUNTER_CLOCKWISE(-QUARTER_TURN_DEGREES),
}

/**
 * Original orientation, independent of the normal surface-selection fallback.
 * Thin timeline rows can defer a detail lookup until the live stream actually needs it.
 */
sealed interface LivePortraitRotation {
    data class Known(val turn: PortraitQuarterTurn) : LivePortraitRotation
    class Lookup(val resolve: suspend () -> PortraitQuarterTurn?) : LivePortraitRotation
}
