package nl.giejay.android.tv.immich.assets.feed

import androidx.annotation.StringRes
import nl.giejay.android.tv.immich.R
import nl.giejay.android.tv.immich.shared.prefs.ContentType

/**
 * A home section that shows a grid of assets and opens the slideshow. Partners and folders have
 * their own screens: they do not share this query shape.
 */
enum class AssetFeedSource(
    @StringRes val titleRes: Int,
    val fixedContentType: ContentType? = null,
    @StringRes val emptyMessageRes: Int = R.string.asset_feed_empty,
    @StringRes val errorTitleRes: Int = R.string.asset_feed_error_title,
) {
    PHOTOS(R.string.photos),
    VIDEOS(
        R.string.videos,
        fixedContentType = ContentType.VIDEO,
        emptyMessageRes = R.string.video_feed_empty,
        errorTitleRes = R.string.video_feed_error_title,
    ),
    RANDOM(R.string.random),
    RECENT(R.string.recent),
    SEASONAL(R.string.seasonal),
    ;

    /** Chronological feeds can be sorted; the others arrive in (re)shuffled order. */
    val supportsSort: Boolean
        get() = this == PHOTOS || this == VIDEOS

    /** Random feeds show a flat grid; chronological feeds keep their day headers. */
    val groupsByDay: Boolean
        get() = supportsSort

    /**
     * `/search/random` has no next page: the server returns a fresh random sample per request, so
     * "more" is decided by whether a full page came back.
     */
    val isRandomBacked: Boolean
        get() = !supportsSort
}
