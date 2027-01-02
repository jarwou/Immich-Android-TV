package nl.giejay.mediaslider.plugin

import android.view.KeyEvent
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.exoplayer.ExoPlayer
import com.zeuskartik.mediaslider.R
import nl.giejay.mediaslider.config.VideoScrubSpeed
import timber.log.Timber

/** Video-specific speed and fractional seek controls, independent of the main slideshow chrome. */
internal class VideoReviewControls(
    private val currentPlayer: () -> ExoPlayer?,
    private val onScrubStart: () -> Unit,
    private val onInteraction: () -> Unit,
    private val holdSpeed: () -> VideoScrubSpeed = { VideoScrubSpeed.DOUBLE },
) {
    private var touchPlayer: ExoPlayer? = null
    private var selectedSpeed = VideoReviewSpeed.NORMAL
    private var fineScrubbing = true
    private var keyScrubber: VideoKeyScrubber? = null

    fun bind(views: ControlsBarViews, allowSeekBarPlayPause: Boolean) {
        views.speedButton.setOnClickListener {
            currentPlayer()?.let { player ->
                selectedSpeed = selectedSpeed.next()
                applySelectedSpeed()
                Timber.d("Video review playback speed: %s", player.playbackParameters.speed)
                update(views)
            }
            onInteraction()
        }
        keyScrubber?.discard()
        val scrubber = VideoKeyScrubber(
            currentPlayer = currentPlayer,
            onTarget = { position -> updatePosition(views, position) },
            onInteraction = onInteraction,
            holdSpeed = holdSpeed,
            frameStep = true,
        )
        keyScrubber = scrubber
        scrubber.coarseTimeline = !fineScrubbing
        views.scrubButton.setOnClickListener {
            fineScrubbing = !fineScrubbing
            scrubber.coarseTimeline = !fineScrubbing
            updateScrubLabel(views)
            onInteraction()
        }
        updateScrubLabel(views)
        views.seekBar.setOnSeekBarChangeListener(seekListener(views))
        val previousFocusListener = views.seekBar.onFocusChangeListener
        views.seekBar.setOnFocusChangeListener { view, focused ->
            previousFocusListener?.onFocusChange(view, focused)
            if (!focused) scrubber.finishHold()
            update(views)
        }
        views.seekBar.setOnKeyListener { _, _, event ->
            handleSeekBarKey(views, scrubber, event, allowSeekBarPlayPause)
        }
    }

    private fun handleSeekBarKey(
        views: ControlsBarViews,
        scrubber: VideoKeyScrubber,
        event: KeyEvent,
        allowPlayPause: Boolean,
    ): Boolean = when (event.keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> when (event.action) {
            KeyEvent.ACTION_DOWN -> scrubber.keyDown(
                event.keyCode, event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT, event.repeatCount > 0,
            )
            KeyEvent.ACTION_UP -> scrubber.keyUp(event.keyCode, event.isCanceled)
            else -> false
        }
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
            if (allowPlayPause && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                scrubber.finishHold()
                views.playPauseButton.performClick()
            }
            allowPlayPause
        }
        else -> false
    }

    /** New players start at 1×; retain the selected speed for the lifetime of this viewer. */
    fun applySelectedSpeed() {
        keyScrubber?.discardIfPlayerChanged()
        val player = currentPlayer() ?: return
        if (player.playbackParameters.speed != selectedSpeed.multiplier) {
            player.setPlaybackSpeed(selectedSpeed.multiplier)
        }
    }

    fun finishScrub() {
        keyScrubber?.finishHold()
    }

    fun discardScrub() {
        keyScrubber?.discard()
        touchPlayer = null
    }

    fun reset() {
        discardScrub()
        keyScrubber = null
        selectedSpeed = VideoReviewSpeed.NORMAL
        fineScrubbing = true
    }

    private fun updateScrubLabel(views: ControlsBarViews) {
        val label = if (fineScrubbing) R.string.slider_scrub_on else R.string.slider_scrub_off
        val text = views.scrubButton.context.getString(label)
        views.scrubLabel.setReviewText(text)
        views.scrubButton.contentDescription = text
    }

    fun update(views: ControlsBarViews) {
        val player = currentPlayer() ?: return
        player.traceStressPlayback()
        val speed = player.reviewSpeed()
        val label = when (speed) {
            VideoReviewSpeed.NORMAL -> R.string.slider_speed_normal
            VideoReviewSpeed.HALF -> R.string.slider_speed_half
            VideoReviewSpeed.QUARTER -> R.string.slider_speed_quarter
        }
        views.speedLabel.setReviewText(views.speedLabel.context.getString(label))
        val speedDescription = views.speedButton.context.getString(
            R.string.slider_speed_description, views.speedLabel.text,
        )
        if (views.speedButton.contentDescription != speedDescription) {
            views.speedButton.contentDescription = speedDescription
        }
        if (touchPlayer !== player) {
            updatePosition(views, keyScrubber?.targetPositionMs ?: player.currentPosition)
        }
    }

    private fun updatePosition(views: ControlsBarViews, positionMs: Long) {
        val player = currentPlayer() ?: return
        val duration = player.reviewDuration()
        if (duration <= 0L) return
        val position = positionMs.coerceIn(0L, duration)
        val step = VIDEO_TIMELINE_TICK_MS
        val max = videoSeekMax(duration, step)
        if (views.seekBar.max != max) views.seekBar.max = max
        views.seekBar.keyProgressIncrement = 1
        val progress = if (position == duration) max else videoSeekTick(position, step)
        if (views.seekBar.progress != progress) views.seekBar.progress = progress
        views.positionText.setReviewText(formatReviewTime(position, precise = views.seekBar.hasFocus()))
        views.durationText.setReviewText(formatReviewTime(duration))
    }

    // Avoid unnecessary layout and accessibility updates on every poll (especially while paused).
    private fun TextView.setReviewText(value: String) {
        if (text.toString() != value) text = value
    }

    private fun seekListener(views: ControlsBarViews): SeekBar.OnSeekBarChangeListener =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) {
                keyScrubber?.finishHold()
                touchPlayer = currentPlayer()
                onScrubStart()
            }

            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                currentPlayer()?.let { player ->
                    val duration = player.reviewDuration()
                    if (duration <= 0L) return@let
                    val target = videoSeekPosition(progress, duration, VIDEO_TIMELINE_TICK_MS)
                    // A touch drag issues only one exact seek at release; accessibility taps still seek immediately.
                    if (touchPlayer == null) player.seekForReview(target)
                    views.positionText.setReviewText(formatReviewTime(target, precise = seekBar.hasFocus()))
                }
                onInteraction()
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                val player = touchPlayer
                touchPlayer = null
                if (player != null && currentPlayer() === player && player.reviewDuration() > 0L) {
                    val target = videoSeekPosition(
                        seekBar.progress, player.reviewDuration(), VIDEO_TIMELINE_TICK_MS,
                    )
                    player.seekForReview(target)
                }
                update(views)
                onInteraction()
            }
        }
}
