package nl.giejay.mediaslider.view

import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.media3.ui.PlayerView
import nl.giejay.mediaslider.model.PortraitQuarterTurn

/**
 * Rotate the entire TextureView-based PlayerView, not its internal texture matrix (which
 * Media3 manages itself). Give the player the swapped bounds so its normal fit mode produces
 * an upright, letterboxed portrait without distortion or clipping. Controls/poster stay outside.
 */
internal fun PlayerView.layoutForPortraitTurn(width: Int, height: Int, turn: PortraitQuarterTurn?) {
    if (turn == null && rotation == 0f) return
    val degrees = turn?.degrees?.toFloat() ?: 0f
    val params = layoutParams as FrameLayout.LayoutParams
    val correctedWidth = if (turn != null && height > 0) height else MATCH_PARENT
    val correctedHeight = if (turn != null && width > 0) width else MATCH_PARENT
    if (params.width != correctedWidth || params.height != correctedHeight || params.gravity != Gravity.CENTER) {
        params.width = correctedWidth
        params.height = correctedHeight
        params.gravity = Gravity.CENTER
        layoutParams = params
    }
    rotation = degrees
}
