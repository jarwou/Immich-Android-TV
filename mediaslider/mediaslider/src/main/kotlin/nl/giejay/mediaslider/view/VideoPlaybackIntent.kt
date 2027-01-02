package nl.giejay.mediaslider.view

import androidx.media3.common.Player

/** Transport actions represent playback intent, even before the decoder has rendered a frame. */
internal fun Player.hasVideoPlaybackIntent(): Boolean =
    hasVideoPlaybackIntent(playWhenReady, playbackState, playerError != null)

internal fun hasVideoPlaybackIntent(playWhenReady: Boolean, playbackState: Int, hasError: Boolean): Boolean =
    playWhenReady && playbackState != Player.STATE_ENDED && !hasError
