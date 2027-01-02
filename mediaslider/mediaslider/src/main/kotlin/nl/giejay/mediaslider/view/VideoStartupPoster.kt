package nl.giejay.mediaslider.view

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target

/** Each page keeps its own preview above the video surface until a real frame is rendered. */
internal class VideoStartupPoster(
    private val image: ImageView,
    private val spinner: ProgressBar,
    private val onVisible: () -> Unit,
) {
    val preview: BitmapDrawable? get() = image.drawable as? BitmapDrawable

    fun load(url: String?) {
        show()
        if (url.isNullOrBlank()) {
            Glide.with(image).clear(image)
            return
        }
        Glide.with(image)
            .load(url)
            .centerInside()
            .disallowHardwareConfig()
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean,
                ): Boolean = false

                override fun onResourceReady(
                    resource: Drawable, model: Any, target: Target<Drawable>, dataSource: DataSource,
                    isFirstResource: Boolean,
                ): Boolean {
                    // Report after Glide installs the drawable, not when a network response arrives.
                    image.post { reportIfVisible() }
                    return false
                }
            })
            .into(image)
    }

    fun reportIfVisible() {
        if (image.visibility == View.VISIBLE && preview != null) onVisible()
    }

    fun show() {
        image.visibility = View.VISIBLE
        spinner.visibility = View.VISIBLE
        image.elevation = 1f
        spinner.elevation = 2f
    }

    fun hideSpinner() {
        spinner.visibility = View.GONE
    }

    fun hide() {
        image.visibility = View.GONE
        hideSpinner()
    }

    fun clear() {
        Glide.with(image).clear(image)
        image.setImageDrawable(null)
        hide()
    }
}
