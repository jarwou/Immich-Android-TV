package nl.giejay.mediaslider.view

import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.abs

private const val QUARTER_TURN_DEGREES = 90

/**
 * Rotate the entire TextureView-based PlayerView, not its internal texture matrix (which
 * Media3 manages itself). Give the player the swapped bounds so its normal fit mode produces
 * an upright, letterboxed portrait without distortion or clipping. A half turn keeps the normal
 * bounds. Controls/poster stay outside.
 */
internal fun PlayerView.layoutForVideoTurn(width: Int, height: Int, turnDegrees: Int) {
    if (turnDegrees == 0 && rotation == 0f) return
    val quarterTurn = abs(turnDegrees) == QUARTER_TURN_DEGREES
    val params = layoutParams as FrameLayout.LayoutParams
    val correctedWidth = if (quarterTurn && height > 0) height else MATCH_PARENT
    val correctedHeight = if (quarterTurn && width > 0) width else MATCH_PARENT
    if (params.width != correctedWidth || params.height != correctedHeight || params.gravity != Gravity.CENTER) {
        params.width = correctedWidth
        params.height = correctedHeight
        params.gravity = Gravity.CENTER
        layoutParams = params
    }
    rotation = turnDegrees.toFloat()
}
