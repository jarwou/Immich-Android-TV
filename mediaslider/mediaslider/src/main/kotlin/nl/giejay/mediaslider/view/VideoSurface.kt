package nl.giejay.mediaslider.view

import androidx.annotation.LayoutRes
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import com.zeuskartik.mediaslider.R
import nl.giejay.mediaslider.model.PortraitQuarterTurn

private const val UPRIGHT_ORIENTATION = 1

/** The kind of view a video is drawn on, with the layout holding a `PlayerView` of that kind. */
enum class VideoSurface(@param:LayoutRes internal val playerLayout: Int) {
    /** The default: the decoder's frames go straight to the display, so the colours are the device's own. */
    SURFACE_VIEW(R.layout.player_surface_view),

    /**
     * Drawn by the GPU as part of the app's window. It honours the stream's rotation flag, which some
     * TVs ignore on a `SurfaceView` (#7). Some devices swap the colours here; see [correctSwappedChroma].
     */
    TEXTURE_VIEW(R.layout.player_texture_view),
}

/**
 * The surface to start on before the stream has been read, or null when only the stream can tell.
 * Having it in place early lets the decoder start on it instead of on a temporary surface.
 *
 * @param orientation the asset's EXIF orientation; 1 is upright
 * @param surfaceViewFailed whether playing this video on a `SurfaceView` already gave an error
 */
fun initialVideoSurface(orientation: Int, surfaceViewFailed: Boolean): VideoSurface? = when {
    surfaceViewFailed -> VideoSurface.TEXTURE_VIEW
    orientation == UPRIGHT_ORIENTATION -> VideoSurface.SURFACE_VIEW
    else -> null
}

/**
 * The surface for the selected video track. This looks at the rotation flag of the stream itself and
 * not at the asset's EXIF orientation by default: Immich normally bakes the rotation into the frames.
 * A confirmed missing live-stream rotation requires a TextureView for the manual correction.
 *
 * @param surfaceViewFailed whether playing this video on a `SurfaceView` already gave an error
 */
fun Tracks.videoSurface(surfaceViewFailed: Boolean, missingRotation: PortraitQuarterTurn? = null): VideoSurface {
    val isRotated = missingRotation != null || (selectedVideoFormat()?.rotationDegrees ?: 0) != 0
    return if (isRotated || surfaceViewFailed) VideoSurface.TEXTURE_VIEW else VideoSurface.SURFACE_VIEW
}

/**
 * The live QSV path can drop the source display matrix while keeping landscape frames.
 * A selected upright/flagged or direct-playback track must never be rotated again.
 */
fun Tracks.mayBeMissingLivePortraitRotation(
    isLive: Boolean,
    decodedSize: VideoSize? = null,
): Boolean {
    val format = selectedVideoFormat() ?: return false
    // Prefer the decoder's dimensions once known; an HLS manifest can advertise the source's size.
    val width = decodedSize?.width?.takeIf { it > 0 } ?: format.width
    val height = decodedSize?.height?.takeIf { it > 0 } ?: format.height
    return isLive && format.rotationDegrees == 0 && height > 0 && width > height
}

@OptIn(UnstableApi::class)
private fun Tracks.selectedVideoFormat(): Format? =
    groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        .firstNotNullOfOrNull { group ->
            (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
        }
