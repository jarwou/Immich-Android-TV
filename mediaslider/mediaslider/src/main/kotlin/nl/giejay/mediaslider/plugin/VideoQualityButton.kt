package nl.giejay.mediaslider.plugin

import android.app.AlertDialog
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.zeuskartik.mediaslider.R
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.config.VideoQuality
import nl.giejay.mediaslider.model.SliderItem

/** Compact mode label; the dialog makes all three choices directly accessible by D-pad. */
@OptIn(UnstableApi::class)
internal class VideoQualityButton {
    private var dialog: AlertDialog? = null

    fun show(
        views: ControlsBarViews,
        config: MediaSliderConfiguration?,
        item: SliderItem?,
        onSelect: (VideoQuality) -> Unit,
        onDismiss: () -> Unit,
    ) {
        if (config == null || item?.qualitySources == null || dialog != null) return
        val context = views.qualityButton.context
        val modes = VideoQuality.entries
        val labels = modes.map { context.getString(it.dialogLabel()) }.toTypedArray()
        val checked = config.videoQuality.displayedMode(item, config.playback.preferLiveVideo)
            ?.let(modes::indexOf) ?: -1
        val chooser = AlertDialog.Builder(context)
            .setTitle(R.string.slider_video_quality)
            .setSingleChoiceItems(labels, checked) { choice, index ->
                choice.dismiss()
                onSelect(modes[index])
            }
            .setOnDismissListener {
                dialog = null
                onDismiss()
            }
            .create()
        dialog = chooser
        chooser.show()
        // The list, not the underlying transport bar, must own the remote's first key.
        chooser.listView.requestFocus()
        chooser.listView.setSelection(checked.coerceAtLeast(0))
    }

    fun update(views: ControlsBarViews, config: MediaSliderConfiguration?, item: SliderItem?, player: ExoPlayer?) {
        if (config == null || item?.qualitySources == null) {
            if (views.qualityButton.hasFocus()) views.playPauseButton.requestFocus()
            views.qualityButton.visibility = View.GONE
            return
        }
        views.qualityButton.visibility = View.VISIBLE
        val selected = config.videoQuality.displayedMode(item, config.playback.preferLiveVideo)
        val context = views.qualityButton.context
        val label = context.getString(selected?.label() ?: R.string.slider_quality_server)
        if (views.qualityLabel.text.toString() != label) views.qualityLabel.text = label
        val size = player?.videoSize
        val description = if (size != null && size.width > 0 && size.height > 0) {
            context.getString(R.string.slider_quality_resolution, label, size.width, size.height)
        } else context.getString(R.string.slider_quality_description, label)
        if (views.qualityButton.contentDescription != description) views.qualityButton.contentDescription = description
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    private fun VideoQuality.dialogLabel(): Int = when (this) {
        VideoQuality.AUTO -> R.string.slider_quality_auto_option
        VideoQuality.LIVE -> R.string.slider_quality_live_option
        VideoQuality.ORIGINAL -> R.string.slider_quality_original
    }

    private fun VideoQuality.label(): Int = when (this) {
        VideoQuality.AUTO -> R.string.slider_quality_auto
        VideoQuality.ORIGINAL -> R.string.slider_quality_original
        VideoQuality.LIVE -> R.string.slider_quality_live
    }
}
