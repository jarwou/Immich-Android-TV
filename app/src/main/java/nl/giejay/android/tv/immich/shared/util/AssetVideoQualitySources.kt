package nl.giejay.android.tv.immich.shared.util

import nl.giejay.android.tv.immich.api.model.Asset
import nl.giejay.android.tv.immich.api.util.ApiUtil
import nl.giejay.mediaslider.config.VideoQualitySources

/** Keep native original, live HLS and server-selected playback endpoints distinct. */
internal fun Asset.qualitySources(host: String, apiKey: String?): VideoQualitySources? {
    val original = ApiUtil.getFileUrl(host, id, type, forceOriginal = true, apiKey = apiKey)
    val playback = ApiUtil.getFileUrl(host, id, type, apiKey = apiKey)
    return if (original == null || playback == null) {
        null
    } else {
        VideoQualitySources(original, ApiUtil.getLiveVideoUrl(host, id), playback)
    }
}
