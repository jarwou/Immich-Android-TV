package nl.giejay.android.tv.immich.ui.components

import com.google.common.truth.Truth.assertThat
import nl.giejay.android.tv.immich.R
import nl.giejay.android.tv.immich.home.HOME_OVERVIEW_ID
import nl.giejay.android.tv.immich.home.HomeSection
import org.junit.Test

class BentoIconsTest {

    @Test
    fun everyNavigationDestinationHasItsOwnIcon() {
        val sections = HomeSection.entries.filter { it.isNavDestination }
        val icons = sections.map { navIconForSection(it.name) }
        assertThat(icons).doesNotContain(R.drawable.ic_bento_home)
        assertThat(icons.distinct()).hasSize(sections.size)
        assertThat(navIconForSection(HomeSection.VIDEOS.name)).isEqualTo(R.drawable.ic_bento_videos)
        assertThat(navIconForSection(HomeSection.PHOTOS.name)).isEqualTo(R.drawable.ic_bento_photos)
    }

    @Test
    fun homeAndUnknownDestinationsUseTheHomeIcon() {
        assertThat(navIconForSection(HOME_OVERVIEW_ID)).isEqualTo(R.drawable.ic_bento_home)
        assertThat(navIconForSection("unknown")).isEqualTo(R.drawable.ic_bento_home)
    }
}
