package nl.giejay.mediaslider.config

import nl.giejay.mediaslider.model.SliderItem

/** Explicit selection is scoped to the viewer, leaving existing global settings intact. */
enum class VideoQuality { AUTO, ORIGINAL, LIVE }

/** Actual original, configured live stream, and server-selected playback are distinct routes. */
data class VideoQualitySources(val original: String, val live: String?, val server: String)

internal enum class VideoSourceKind { ORIGINAL, LIVE, SERVER }

internal data class VideoSource(val url: String, val kind: VideoSourceKind)

/** A clip which has failed native playback is not probed again during this viewer session. */
class VideoQualitySession {
    var selected: VideoQuality? = null
        private set
    private val failedNative = mutableSetOf<String>()

    fun select(quality: VideoQuality) {
        selected = quality
    }

    internal fun markNativeFailed(id: String) {
        failedNative.add(id)
    }

    internal fun sources(item: SliderItem, preferLive: Boolean): List<VideoSource> {
        val urls = item.qualitySources
        val legacy = item.url?.let {
            VideoSource(it, if (it == urls?.original) VideoSourceKind.ORIGINAL else VideoSourceKind.SERVER)
        }
        val legacyLive = item.liveVideoUrl?.let { VideoSource(it, VideoSourceKind.LIVE) }
        if (selected == null || urls == null) {
            return listOfNotNull(legacyLive.takeIf { preferLive }, legacy)
        }
        val original = VideoSource(urls.original, VideoSourceKind.ORIGINAL)
        val live = urls.live?.let { VideoSource(it, VideoSourceKind.LIVE) }
        val server = VideoSource(urls.server, VideoSourceKind.SERVER)
        return when (selected) {
            VideoQuality.AUTO -> listOfNotNull(original.takeUnless { item.id in failedNative }, live, server)
            VideoQuality.ORIGINAL -> listOf(original)
            VideoQuality.LIVE -> listOfNotNull(live, server)
            null -> listOfNotNull(legacy)
        }
    }

    /** A legacy setting has a concrete checked choice only when its first route matches that choice. */
    internal fun displayedMode(item: SliderItem, preferLive: Boolean): VideoQuality? =
        selected ?: when {
            preferLive && item.liveVideoUrl != null -> VideoQuality.LIVE
            item.qualitySources?.original != null && item.url == item.qualitySources.original -> VideoQuality.ORIGINAL
            else -> null
        }

    /** Do not allocate speculative native video decoders beside the active decoder. */
    internal fun allowsLivePreload(item: SliderItem, preferLive: Boolean): Boolean =
        selected != VideoQuality.AUTO && sources(item, preferLive).firstOrNull()?.kind == VideoSourceKind.LIVE
}
