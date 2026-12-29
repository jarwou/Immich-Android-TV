package nl.giejay.mediaslider.plugin

import android.widget.SeekBar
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

    fun bind(views: ControlsBarViews) {
        views.speedButton.setOnClickListener {
            currentPlayer()?.let { player ->
                val next = VideoReviewSpeed.from(player.playbackParameters.speed).next()
                player.setPlaybackSpeed(next.multiplier)
                Timber.d("Video review playback speed: %s", player.playbackParameters.speed)
                update(views)
            }
            onInteraction()
        }
        views.seekBar.setOnSeekBarChangeListener(seekListener(views))
    }

    fun update(views: ControlsBarViews) {
        val player = currentPlayer() ?: return
        val speed = VideoReviewSpeed.from(player.playbackParameters.speed)
        val label = when (speed) {
            VideoReviewSpeed.NORMAL -> R.string.slider_speed_normal
            VideoReviewSpeed.HALF -> R.string.slider_speed_half
            VideoReviewSpeed.QUARTER -> R.string.slider_speed_quarter
        }
        views.speedLabel.setText(label)
        views.speedButton.contentDescription = views.speedButton.context.getString(
            R.string.slider_speed_description, views.speedLabel.text,
        )
        val duration = player.contentDuration
        if (duration <= 0L) return
        val position = player.currentPosition.coerceIn(0L, duration)
        if (!isSeeking) {
            val max = videoSeekMax(duration)
            if (views.seekBar.max != max) views.seekBar.max = max
            // Android's default key increment is a percentage of the entire duration.
            views.seekBar.keyProgressIncrement = 1
            views.seekBar.progress = if (position == duration) max else videoSeekTick(position)
        }
        views.positionText.text = formatReviewTime(position)
        views.durationText.text = formatReviewTime(duration)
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
