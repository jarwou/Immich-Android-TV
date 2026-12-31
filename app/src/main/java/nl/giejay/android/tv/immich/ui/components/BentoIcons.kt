package nl.giejay.android.tv.immich.ui.components

import androidx.annotation.DrawableRes
import nl.giejay.android.tv.immich.R
import nl.giejay.android.tv.immich.home.HOME_OVERVIEW_ID
import nl.giejay.android.tv.immich.home.HomeSection

private val navIcons = mapOf(
    HOME_OVERVIEW_ID to R.drawable.ic_bento_home,
    HomeSection.SEARCH.name to R.drawable.ic_bento_search,
    HomeSection.TIMELINE.name to R.drawable.ic_bento_timeline,
    HomeSection.ALBUMS.name to R.drawable.ic_bento_albums,
    HomeSection.PEOPLE.name to R.drawable.ic_bento_people,
    HomeSection.RECENT.name to R.drawable.ic_bento_recent,
    HomeSection.PHOTOS.name to R.drawable.ic_bento_photos,
    HomeSection.VIDEOS.name to R.drawable.ic_bento_videos,
    HomeSection.RANDOM.name to R.drawable.ic_bento_random,
    HomeSection.SEASONAL.name to R.drawable.ic_bento_seasonal,
    HomeSection.FOLDERS.name to R.drawable.ic_bento_folders,
    HomeSection.PARTNERS.name to R.drawable.ic_bento_partners,
    HomeSection.SETTINGS.name to R.drawable.ic_bento_settings,
)

@DrawableRes
fun navIconForSection(id: String): Int = navIcons[id] ?: R.drawable.ic_bento_home
