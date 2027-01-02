package nl.giejay.mediaslider.plugin

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.zeuskartik.mediaslider.R
import nl.giejay.mediaslider.model.SliderItemViewHolder
import timber.log.Timber

/** Opens the same external URI as before; logs only its route, never the API key. */
internal fun openInExternalPlayer(context: Context, item: SliderItemViewHolder?) {
    val url = item?.url ?: return
    val route = if (url == item.mainItem.qualitySources?.original) "ORIGINAL" else "SERVER"
    Timber.tag("VideoPlaybackSource").d("External player route=%s", route)
    val intent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(Uri.parse(url), "video/*") }
    val chooser = Intent.createChooser(intent, context.getString(R.string.open_in_external_player))
    if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.no_external_player_found, Toast.LENGTH_SHORT).show()
    }
}
