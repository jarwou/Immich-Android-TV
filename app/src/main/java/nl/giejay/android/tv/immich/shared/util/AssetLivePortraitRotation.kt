package nl.giejay.android.tv.immich.shared.util

import nl.giejay.android.tv.immich.api.model.Asset
import nl.giejay.mediaslider.model.LivePortraitRotation
import nl.giejay.mediaslider.model.PortraitQuarterTurn

private const val EXIF_ROTATE_CLOCKWISE = 6
private const val EXIF_ROTATE_COUNTER_CLOCKWISE = 8

/**
 * Only supply rotation evidence when the source is a portrait and the orientation is known,
 * or can be retrieved from the asset detail. Do not use SliderItem's guessed orientation.
 */
internal fun Asset.livePortraitRotation(): LivePortraitRotation? {
    if (type != "VIDEO" || displayRatio()?.let { it < 1.0 } != true) return null
    val turn = portraitTurn()
    return when {
        turn != null -> LivePortraitRotation.Known(turn)
        exifInfo?.orientation == null -> LivePortraitRotation.Lookup {
            AssetDetailCache.get(id).getOrNull()?.portraitTurn()
        }
        else -> null
    }
}

private fun Asset.portraitTurn(): PortraitQuarterTurn? {
    if (displayRatio()?.let { it < 1.0 } != true) return null
    return when (exifInfo?.orientation) {
        EXIF_ROTATE_CLOCKWISE -> PortraitQuarterTurn.CLOCKWISE
        EXIF_ROTATE_COUNTER_CLOCKWISE -> PortraitQuarterTurn.COUNTER_CLOCKWISE
        else -> null
    }
}

private const val EXIF_ROTATE_HALF_TURN = 3
private const val EXIF_NORMAL = 1

/** Immich may omit or normalise the orientation of a 180-degree source. Its dimensions alone prove nothing. */
internal fun Asset.mayHaveLostLandscapeRotation(): Boolean {
    val orientation = exifInfo?.orientation
    return type == "VIDEO" && displayRatio()?.let { it > 1.0 } == true &&
        (orientation == null || orientation == EXIF_NORMAL || orientation == EXIF_ROTATE_HALF_TURN)
}
