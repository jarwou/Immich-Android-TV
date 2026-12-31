package nl.giejay.mediaslider.plugin

import android.view.KeyEvent
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.exoplayer.ExoPlayer
import com.zeuskartik.mediaslider.R
import timber.log.Timber

/** Video-specific speed and fractional seek controls, independent of the main slideshow chrome. */
internal class VideoReviewControls(
    private val currentPlayer: () -> ExoPlayer?,
    private val onScrubStart: () -> Unit,
    private val onInteraction: () -> Unit,
) {
    private var isSeeking = false
    private var selectedSpeed = VideoReviewSpeed.NORMAL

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
        views.seekBar.setOnSeekBarChangeListener(seekListener(views))
        if (allowSeekBarPlayPause) {
            views.seekBar.setOnKeyListener { _, keyCode, event ->
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                            views.playPauseButton.performClick()
                        }
                        true
                    }
                    else -> false
                }
            }
        }
    }

    /** New players start at 1×; retain the selected speed for the lifetime of this viewer. */
    fun applySelectedSpeed() {
        val player = currentPlayer() ?: return
        if (player.playbackParameters.speed != selectedSpeed.multiplier) {
            player.setPlaybackSpeed(selectedSpeed.multiplier)
        }
    }

    fun reset() {
        isSeeking = false
        selectedSpeed = VideoReviewSpeed.NORMAL
    }

    fun update(views: ControlsBarViews) {
        val player = currentPlayer() ?: return
        val speed = VideoReviewSpeed.from(player.playbackParameters.speed)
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
        val duration = player.contentDuration
        if (duration <= 0L) return
        val position = player.currentPosition.coerceIn(0L, duration)
        if (!isSeeking) {
            val max = videoSeekMax(duration)
            if (views.seekBar.max != max) views.seekBar.max = max
            // Android's default key increment is a percentage of the entire duration.
            views.seekBar.keyProgressIncrement = 1
            val progress = if (position == duration) max else videoSeekTick(position)
            if (views.seekBar.progress != progress) views.seekBar.progress = progress
        }
        views.positionText.setReviewText(formatReviewTime(position))
        views.durationText.setReviewText(formatReviewTime(duration))
    }

    // Avoid unnecessary layout and accessibility updates on every poll (especially while paused).
    private fun TextView.setReviewText(value: String) {
        if (text.toString() != value) text = value
    }

    private fun seekListener(views: ControlsBarViews): SeekBar.OnSeekBarChangeListener =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) {
                isSeeking = true
                onScrubStart()
            }

            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    currentPlayer()?.let { player ->
                        val duration = player.contentDuration
                        if (duration > 0L) player.seekTo(videoSeekPosition(progress, duration))
                    }
                    onInteraction()
                }
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                isSeeking = false
                update(views)
                onInteraction()
            }
        }
}
