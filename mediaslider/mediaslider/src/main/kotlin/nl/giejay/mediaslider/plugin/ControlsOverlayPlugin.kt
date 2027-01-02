package nl.giejay.mediaslider.plugin

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.constraintlayout.widget.ConstraintLayout
import com.zeuskartik.mediaslider.R
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.config.VideoScrubSpeed
import timber.log.Timber
import nl.giejay.mediaslider.model.SliderItemType
import nl.giejay.mediaslider.model.SliderItemViewHolder
import nl.giejay.mediaslider.overlay.SliderStyle
import nl.giejay.mediaslider.view.MediaSliderController
import nl.giejay.mediaslider.view.SlideshowDirection

private const val BAR_BOTTOM_MARGIN_DP = 22
private const val PROGRESS_HEIGHT_DP = 3
private const val BAR_ELEVATION_DP = 24f
private const val VIDEO_PROGRESS_POLL_MS = 500L

/**
 * Floating glass Bento slideshow controls bar + slim bottom slide progress bar (ADR 0002).
 * Shown on D-pad Center / Enter / Down in interactive playback, or toggled with Up / Down
 * during the screensaver while Center / Enter remains free to exit.
 */
@Suppress("TooManyFunctions")
class ControlsOverlayPlugin(
    private val callbacks: ControlsOverlayCallbacks = ControlsOverlayCallbacks(),
) : SliderViewPlugin, SliderControllerPlugin, SliderKeyEventPlugin {

    private var views: ControlsBarViews? = null
    private var rootParent: ConstraintLayout? = null
    private var currentConfig: MediaSliderConfiguration? = null
    private var currentController: MediaSliderController? = null
    private var currentItem: SliderItemViewHolder? = null
    private var currentIndex: Int = 0
    private var isVideoItem: Boolean = false
    private var isShuffleActive: Boolean = false
    private var consumedBackDown: Boolean = false

    private var handler: Handler? = null
    private var autoHide: ControlsAutoHide? = null
    private val videoQualityButton = VideoQualityButton()
    private val videoReviewControls = VideoReviewControls(
        currentPlayer = { currentController?.currentPlayer },
        onScrubStart = { autoHide?.cancel() },
        onInteraction = ::rescheduleAutoHide,
        holdSpeed = { currentConfig?.playback?.scrubSpeed ?: VideoScrubSpeed.DOUBLE },
    )
    private val videoPollRunnable = object : Runnable {
        override fun run() {
            updateVideoProgress()
            if (views?.rootContainer?.visibility == View.VISIBLE) {
                handler?.postDelayed(this, VIDEO_PROGRESS_POLL_MS)
            }
        }
    }

    override fun attachView(rootView: ConstraintLayout) {
        val mainHandler = Handler(Looper.getMainLooper())
        handler = mainHandler
        autoHide = ControlsAutoHide(mainHandler, ::hideControls)
        rootParent = rootView
        val context = rootView.context
        val built = ControlsPillFactory.build(context, SliderStyle(), onInteraction = ::rescheduleAutoHide)
        built.rootContainer.elevation = BAR_ELEVATION_DP * context.resources.displayMetrics.density
        views = built

        val barParams = ConstraintLayout.LayoutParams(
            ConstraintLayout.LayoutParams.WRAP_CONTENT,
            ConstraintLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            bottomMargin = (BAR_BOTTOM_MARGIN_DP * context.resources.displayMetrics.density).toInt()
        }
        val trackParams = ConstraintLayout.LayoutParams(
            ConstraintLayout.LayoutParams.MATCH_CONSTRAINT,
            (PROGRESS_HEIGHT_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1),
        ).apply {
            bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
        }
        rootView.addView(built.progressTrack, trackParams)
        rootView.addView(built.rootContainer, barParams)
        wireButtonListeners(built)
    }
    override fun onLoadConfig(context: SliderViewPluginContext, config: MediaSliderConfiguration) {
        currentConfig = config
        currentController = context.controller
        refreshAppearance()
        updateBottomProgress(config, slideIndex = config.playback.startPosition)
    }
    override fun onPageSettled(
        context: SliderViewPluginContext,
        config: MediaSliderConfiguration,
        sliderItem: SliderItemViewHolder,
        sliderItemIndex: Int,
        handler: Handler,
    ) {
        currentConfig = config
        currentController = context.controller
        currentItem = sliderItem
        currentIndex = sliderItemIndex
        isVideoItem = sliderItem.type == SliderItemType.VIDEO
        updateBottomProgress(config, sliderItemIndex)
        syncBarState()
    }

    override fun onPageSelected(context: SliderViewPluginContext, sliderItemIndex: Int) {
        videoQualityButton.dismiss()
        videoReviewControls.discardScrub()
    }

    override fun onConfigureController(context: ControllerPluginContext) {
        currentConfig = context.config
        currentController = context.controller
        currentItem = context.sliderItem
        currentIndex = context.sliderItemIndex
        isVideoItem = context.isVideo
        if (isVideoItem) videoReviewControls.applySelectedSpeed()
        syncBarState()
    }

    override fun onSlideshowStarted(
        itemType: SliderItemType?,
        controller: MediaSliderController,
        config: MediaSliderConfiguration,
        context: Context,
        handler: Handler,
    ) {
        currentController = controller
        currentConfig = config
        refreshAppearance()
        rescheduleAutoHide()
    }

    override fun onSlideShowStopped(controller: MediaSliderController, handler: Handler) {
        currentController = controller
        refreshAppearance()
        updateAutoHide()
    }

    override fun onVideoStateChanged(isPlaying: Boolean, isMuted: Boolean) {
        syncPlayPauseIcon()
        views?.muteIcon?.setImageResource(if (isMuted) R.drawable.ic_slider_mute else R.drawable.ic_slider_unmute)
        if (isVideoItem) {
            updateAutoHide()
            if (views?.rootContainer?.visibility == View.VISIBLE) {
                startVideoPolling()
            }
        }
    }

    override fun onKeyDown(event: KeyEvent, state: SliderKeyEventState): SliderKeyEventResult {
        currentController = state.controller
        currentConfig = state.config
        val visible = views?.rootContainer?.visibility == View.VISIBLE
        if (visible) {
            rescheduleAutoHide()
            return handleKeyWhenVisible(event)
        }
        return handleKeyWhenHidden(event)
    }

    override fun onKeyUp(event: KeyEvent, state: SliderKeyEventState): SliderKeyEventResult =
        if (event.keyCode == KeyEvent.KEYCODE_BACK && consumedBackDown) {
            consumedBackDown = false
            SliderKeyEventResult.HANDLED_CONSUME
        } else {
            SliderKeyEventResult.UNHANDLED
        }

    override fun onDestroy(context: SliderViewPluginContext) = cleanup()

    override fun onDestroy(controller: MediaSliderController) = cleanup()

    private fun handleKeyWhenVisible(event: KeyEvent): SliderKeyEventResult = when (event.keyCode) {
        KeyEvent.KEYCODE_BACK -> {
            consumedBackDown = true
            hideControls()
            SliderKeyEventResult.HANDLED_CONSUME
        }
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
            if (shouldHideOnVerticalKey(isUp = event.keyCode == KeyEvent.KEYCODE_DPAD_UP)) {
                hideControls()
                SliderKeyEventResult.HANDLED_CONSUME
            } else {
                SliderKeyEventResult.DISPATCH_TO_SUPER
            }
        }
        KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_MENU -> if (callbacks.allowDetails) {
            hideControls()
            callbacks.onOpenDetails()
            SliderKeyEventResult.HANDLED_CONSUME
        } else {
            SliderKeyEventResult.UNHANDLED
        }
        else -> SliderKeyEventResult.DISPATCH_TO_SUPER
    }

    private fun handleKeyWhenHidden(event: KeyEvent): SliderKeyEventResult = when (event.keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        -> if (callbacks.openOnCenterKey) {
            showControls()
            SliderKeyEventResult.HANDLED_CONSUME
        } else {
            SliderKeyEventResult.UNHANDLED
        }
        KeyEvent.KEYCODE_DPAD_DOWN -> {
            showControls()
            SliderKeyEventResult.HANDLED_CONSUME
        }
        KeyEvent.KEYCODE_DPAD_UP -> if (callbacks.toggleOnUpDown) {
            showControls()
            SliderKeyEventResult.HANDLED_CONSUME
        } else {
            SliderKeyEventResult.UNHANDLED
        }
        KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_MENU -> if (callbacks.allowDetails) {
            callbacks.onOpenDetails()
            SliderKeyEventResult.HANDLED_CONSUME
        } else {
            SliderKeyEventResult.UNHANDLED
        }
        else -> SliderKeyEventResult.UNHANDLED
    }

    private fun shouldHideOnVerticalKey(isUp: Boolean): Boolean = when {
        !callbacks.toggleOnUpDown -> false
        !isVideoItem -> true
        else -> {
            val seekBarFocused = views?.seekBar?.hasFocus() == true
            if (isUp) seekBarFocused else !seekBarFocused
        }
    }

    fun showControls() {
        val v = views ?: return
        consumedBackDown = false
        syncBarState()
        v.rootContainer.visibility = View.VISIBLE
        currentController?.setControlsVisible(true)
        v.focusFirstButton(isVideoItem, currentController?.runningDirection)
        if (isVideoItem) startVideoPolling()
        rescheduleAutoHide()
    }

    /** Return directly to the album action after a review operation. */
    fun showAlbumReviewControls() {
        showControls()
        val button = views?.albumReviewButton?.takeIf { it.visibility == View.VISIBLE } ?: return
        if (!button.requestFocus()) button.post {
            if (button.isShown) button.requestFocus()
        }
    }

    fun hideControls() {
        videoReviewControls.finishScrub()
        autoHide?.cancel()
        stopVideoPolling()
        views?.rootContainer?.visibility = View.GONE
        currentController?.setControlsVisible(false)
    }

    private fun wireButtonListeners(v: ControlsBarViews) {
        v.previousButton.setOnClickListener {
            rescheduleAutoHide()
            currentController?.skipToPreviousAndRestartTimer()
        }
        v.slideshowGroup.backwardButton.setOnClickListener { onSlideshowButton(SlideshowDirection.BACKWARD) }
        v.slideshowGroup.forwardButton.setOnClickListener { onSlideshowButton(SlideshowDirection.FORWARD) }
        v.playPauseButton.setOnClickListener {
            currentController?.toggleVideoPlayPause()
            syncPlayPauseIcon()
            rescheduleAutoHide()
        }
        v.nextButton.setOnClickListener {
            rescheduleAutoHide()
            currentController?.skipToNextAndRestartTimer()
        }
        v.muteButton.setOnClickListener {
            currentController?.toggleMute()
            rescheduleAutoHide()
        }
        v.qualityButton.setOnClickListener {
            autoHide?.cancel()
            videoQualityButton.show(v, currentConfig, currentItem?.mainItem, { quality ->
                videoReviewControls.finishScrub()
                currentController?.selectVideoQuality(quality)
            }, ::rescheduleAutoHide)
        }
        v.externalPlayerButton.setOnClickListener {
            openInExternalPlayer(v.externalPlayerButton.context)
        }
        v.intervalButton.setOnClickListener {
            val current = currentConfig?.playback?.interval ?: ControlsIntervalCycler.PRESETS.first()
            val next = ControlsIntervalCycler.nextInterval(current)
            currentController?.updateInterval(next)
            v.intervalLabel.text = v.intervalLabel.context.getString(R.string.slider_controls_interval_seconds, next)
            callbacks.onIntervalChanged(next)
            rescheduleAutoHide()
        }
        v.shuffleButton.setOnClickListener {
            isShuffleActive = true
            currentController?.shuffleItems()
            refreshAppearance()
            rescheduleAutoHide()
        }
        v.detailsButton.setOnClickListener {
            hideControls()
            callbacks.onOpenDetails()
        }
        v.favoriteButton.setOnClickListener {
            val main = currentItem?.mainItem ?: return@setOnClickListener
            val nextFav = !main.isFavorite
            main.isFavorite = nextFav
            syncFavoriteIcon(nextFav)
            callbacks.onToggleFavorite(main.id, nextFav)
            rescheduleAutoHide()
        }
        v.overlayButton.setOnClickListener {
            hideControls()
            callbacks.onOpenOverlay()
        }
        wireReviewActions(v)
        videoReviewControls.bind(v, allowSeekBarPlayPause = callbacks.openOnCenterKey)
    }

    private fun wireReviewActions(v: ControlsBarViews) {
        v.albumReviewButton.setOnClickListener {
            currentItem?.takeIf { callbacks.allowAlbumReview && isVideoItem }?.let {
                hideControls()
                callbacks.onAlbumReview(it.mainItem.id)
            }
        }
        v.trashButton.setOnClickListener {
            currentItem?.takeIf { callbacks.allowTrashVideo && isVideoItem }
                ?.let { callbacks.onTrashVideo(it.mainItem.id) }
            rescheduleAutoHide()
        }
    }

    private fun onSlideshowButton(direction: SlideshowDirection) {
        currentController?.startTurnOrStopSlideshow(direction)
        rescheduleAutoHide()
    }

    private fun syncBarState() {
        val v = views ?: return
        val cfg = currentConfig
        val item = currentItem
        val hasSecondary = item?.hasSecondaryItem() == true
        v.intervalLabel.text = v.intervalLabel.context.getString(
            R.string.slider_controls_interval_seconds,
            cfg?.playback?.interval ?: ControlsIntervalCycler.PRESETS.first(),
        )
        v.showVideoControls(
            isVideo = isVideoItem,
            canOpenExternally = !item?.url.isNullOrBlank(),
            running = currentController?.runningDirection,
        )
        v.detailsButton.visibility = if (callbacks.allowDetails) View.VISIBLE else View.GONE
        v.favoriteButton.visibility = if (callbacks.allowFavorite && !hasSecondary) View.VISIBLE else View.GONE
        v.overlayButton.visibility = if (callbacks.allowOverlayEditor) View.VISIBLE else View.GONE
        v.showAlbumReviewButton(callbacks.allowAlbumReview && isVideoItem, currentController?.runningDirection)
        v.showTrashButton(callbacks.allowTrashVideo && isVideoItem, currentController?.runningDirection)
        syncPlayPauseIcon()
        syncFavoriteIcon(item?.mainItem?.isFavorite == true)
        videoQualityButton.update(v, cfg, item?.mainItem, currentController?.currentPlayer)
        v.wireFocusOrder(showSeekRow = isVideoItem)
        refreshAppearance()
        if (isVideoItem && v.rootContainer.visibility == View.VISIBLE) {
            updateVideoProgress()
            startVideoPolling()
        } else {
            stopVideoPolling()
        }
    }

    private fun syncPlayPauseIcon() {
        val v = views ?: return
        val playing = currentController?.currentPlayer?.isPlaying == true
        v.playPauseIcon.setImageResource(if (playing) R.drawable.ic_slider_pause else R.drawable.ic_slider_play)
        v.playPauseButton.contentDescription = v.playPauseButton.context.getString(
            if (playing) R.string.media_pause else R.string.media_play,
        )
    }

    private fun syncFavoriteIcon(isFavorite: Boolean) {
        val v = views ?: return
        v.favoriteIcon.setImageResource(if (isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        refreshAppearance()
    }

    private fun refreshAppearance() {
        val v = views ?: return
        val style = currentConfig?.sliderStyle ?: SliderStyle()
        val isFav = currentItem?.mainItem?.isFavorite == true
        ControlsPillFactory.applyStyle(v, style, isShuffleActive, isFav)
        v.slideshowGroup.show(style, currentController?.runningDirection)
    }

    private fun updateBottomProgress(config: MediaSliderConfiguration, slideIndex: Int) {
        val v = views ?: return
        val position = config.positionOf(slideIndex)
        if (!callbacks.showProgressBar || position.totalCount <= 1) {
            v.progressTrack.visibility = View.GONE
            return
        }
        v.progressTrack.visibility = View.VISIBLE
        v.progressTrack.post {
            val trackW = v.progressTrack.width
            if (trackW > 0) {
                v.progressFill.layoutParams = FrameLayout.LayoutParams(
                    (trackW * position.fraction).toInt().coerceAtLeast(1),
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            }
        }
    }

    private fun updateVideoProgress() {
        views?.let {
            videoReviewControls.update(it)
            videoQualityButton.update(it, currentConfig, currentItem?.mainItem, currentController?.currentPlayer)
        }
    }

    private fun openInExternalPlayer(context: Context) {
        val url = currentItem?.url ?: return
        Timber.tag("VideoPlaybackSource").d("External player route=%s", if (url == currentItem?.mainItem?.qualitySources?.original) "ORIGINAL" else "SERVER")
        val intent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(Uri.parse(url), "video/*") }
        val chooser = Intent.createChooser(intent, context.getString(R.string.open_in_external_player))
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.no_external_player_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun isPlaying(): Boolean = if (isVideoItem) {
        currentController?.currentPlayer?.isPlaying == true
    } else {
        currentController?.slideShowPlaying == true
    }

    private fun rescheduleAutoHide() {
        val playback = currentConfig?.playback ?: return
        if (views?.rootContainer?.visibility == View.VISIBLE) autoHide?.restart(playback, isPlaying())
    }

    private fun updateAutoHide() {
        val playback = currentConfig?.playback ?: return
        if (views?.rootContainer?.visibility == View.VISIBLE) autoHide?.update(playback, isPlaying())
    }

    private fun startVideoPolling() {
        handler?.removeCallbacks(videoPollRunnable)
        handler?.post(videoPollRunnable)
    }

    private fun stopVideoPolling() {
        handler?.removeCallbacks(videoPollRunnable)
    }

    private fun cleanup() {
        videoQualityButton.dismiss()
        videoReviewControls.reset()
        autoHide?.cancel()
        stopVideoPolling()
        views?.let { built ->
            (built.rootContainer.parent as? ViewGroup)?.removeView(built.rootContainer)
            (built.progressTrack.parent as? ViewGroup)?.removeView(built.progressTrack)
        }
        handler = null
        autoHide = null
        views = null
        rootParent = null
        currentController = null
        currentConfig = null
    }
}
