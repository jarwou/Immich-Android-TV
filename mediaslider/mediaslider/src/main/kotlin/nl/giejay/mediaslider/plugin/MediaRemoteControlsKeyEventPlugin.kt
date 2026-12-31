package nl.giejay.mediaslider.plugin

import android.view.KeyEvent
import android.view.View
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.config.VideoScrubSpeed
import nl.giejay.mediaslider.model.SliderItemType
import nl.giejay.mediaslider.view.MediaSliderController

/**
 * Remote / D-pad playback controls that stay out of [MediaSliderController]:
 * - Video FF/RW: tap (0.5s) vs fixed-rate hold; edge tap → next/prev asset
 * - Opt-in D-pad Left/Right seek in video ([nl.giejay.mediaslider.config.PlaybackConfig.dpadSeeksInVideo])
 * - Photo FF/RW → next/prev asset
 * - Photo Play/Pause → toggle slideshow
 * - Video Play/Pause → play/pause current player
 * - Back during an active photo slideshow → exit without pausing first
 */
class MediaRemoteControlsKeyEventPlugin : SliderKeyEventPlugin, SliderControllerPlugin {

    private var activeController: MediaSliderController? = null
    private var holdSpeed = VideoScrubSpeed.DOUBLE
    private val scrubber = VideoKeyScrubber(
        currentPlayer = { activeController?.currentPlayer },
        holdSpeed = { holdSpeed },
        canDoubleTap = { it == KeyEvent.KEYCODE_DPAD_LEFT || it == KeyEvent.KEYCODE_DPAD_RIGHT },
        onEdgeTap = { forward ->
            activeController?.let { controller ->
                controller.cancelNextAssetTimer()
                if (forward) controller.goToNextAsset() else controller.goToPreviousAsset()
            }
        },
    )

    override fun onConfigureController(context: ControllerPluginContext) {
        activeController = context.controller
        holdSpeed = context.config.playback.scrubSpeed
        scrubber.discardIfPlayerChanged()
    }

    override fun onControllerVisibilityChanged(
        isVisible: Boolean,
        rootView: View,
        controller: MediaSliderController,
        config: MediaSliderConfiguration,
    ) {
        if (isVisible) {
            scrubber.finishHold()
            scrubber.clearDoubleTap()
        }
    }

    override fun onDestroy(controller: MediaSliderController) {
        scrubber.discard()
        activeController = null
    }

    override fun onKeyDown(event: KeyEvent, state: SliderKeyEventState): SliderKeyEventResult {
        activeController = state.controller
        holdSpeed = state.config.playback.scrubSpeed
        if (state.isControllerVisible ||
            (event.keyCode != KeyEvent.KEYCODE_DPAD_LEFT && event.keyCode != KeyEvent.KEYCODE_DPAD_RIGHT)
        ) {
            scrubber.clearDoubleTap()
        }
        val itemType = state.currentItemType
        val controller = state.controller
        scrubber.discardIfPlayerChanged()
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            scrubber.finishHold()
        }

        if (event.keyCode == KeyEvent.KEYCODE_BACK &&
            state.isSlideshowPlaying &&
            itemType == SliderItemType.IMAGE &&
            !state.isControllerVisible
        ) {
            // Exit the viewer without pausing the slideshow (or flashing the center glyph).
            return SliderKeyEventResult.DISPATCH_TO_SUPER
        }

        if (itemType == SliderItemType.IMAGE &&
            (event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ||
                event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        ) {
            controller.toggleSlideshow(true)
            return SliderKeyEventResult.HANDLED_CONSUME
        }

        if (itemType == SliderItemType.VIDEO && event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            return if (togglePlayPause(controller)) {
                SliderKeyEventResult.HANDLED_CONSUME
            } else {
                SliderKeyEventResult.UNHANDLED
            }
        }

        if (itemType == SliderItemType.IMAGE && isRemoteSeekForward(event.keyCode)) {
            controller.goToNextAsset()
            return SliderKeyEventResult.HANDLED_CONSUME
        }
        if (itemType == SliderItemType.IMAGE && isRemoteSeekRewind(event.keyCode)) {
            controller.goToPreviousAsset()
            return SliderKeyEventResult.HANDLED_CONSUME
        }

        if (itemType == SliderItemType.VIDEO && isRemoteSeekForward(event.keyCode)) {
            return if (scrubber.keyDown(event.keyCode, forward = true, isRepeat = event.repeatCount > 0)) {
                SliderKeyEventResult.HANDLED_CONSUME
            } else {
                SliderKeyEventResult.UNHANDLED
            }
        }
        if (itemType == SliderItemType.VIDEO && isRemoteSeekRewind(event.keyCode)) {
            return if (scrubber.keyDown(event.keyCode, forward = false, isRepeat = event.repeatCount > 0)) {
                SliderKeyEventResult.HANDLED_CONSUME
            } else {
                SliderKeyEventResult.UNHANDLED
            }
        }

        if (itemType == SliderItemType.VIDEO &&
            state.config.playback.dpadSeeksInVideo &&
            !state.isControllerVisible
        ) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT ->
                    return if (scrubber.keyDown(event.keyCode, forward = true, isRepeat = event.repeatCount > 0)) {
                        SliderKeyEventResult.HANDLED_CONSUME
                    } else {
                        SliderKeyEventResult.UNHANDLED
                    }
                KeyEvent.KEYCODE_DPAD_LEFT ->
                    return if (scrubber.keyDown(event.keyCode, forward = false, isRepeat = event.repeatCount > 0)) {
                        SliderKeyEventResult.HANDLED_CONSUME
                    } else {
                        SliderKeyEventResult.UNHANDLED
                    }
            }
        }

        return SliderKeyEventResult.UNHANDLED
    }

    override fun onKeyUp(event: KeyEvent, state: SliderKeyEventState): SliderKeyEventResult {
        activeController = state.controller
        return if (scrubber.keyUp(event.keyCode, event.isCanceled)) {
            SliderKeyEventResult.HANDLED_CONSUME
        } else {
            SliderKeyEventResult.UNHANDLED
        }
    }

    private fun togglePlayPause(controller: MediaSliderController): Boolean {
        val player = controller.currentPlayer ?: return false
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.contentDuration > 0 && player.currentPosition >= player.contentDuration) {
                player.seekToDefaultPosition()
            }
            player.play()
        }
        return true
    }

    private fun isRemoteSeekForward(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ||
            keyCode == KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD ||
            keyCode == KeyEvent.KEYCODE_FORWARD

    private fun isRemoteSeekRewind(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_MEDIA_REWIND ||
            keyCode == KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD
}
