package nl.giejay.android.tv.immich.slider

import arrow.core.Either
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import nl.giejay.android.tv.immich.api.model.Album
import nl.giejay.android.tv.immich.coroutines.CoroutinesTestRule
import org.junit.Rule
import org.junit.Test
import java.util.Date

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewAlbumViewModelTest {
    @get:Rule
    val coroutinesRule = CoroutinesTestRule()

    private val pinned = Album(id = "pinned", albumName = "Z pinned", updatedAt = Date(0), isPinned = true)
    private val ordinary = Album(id = "ordinary", albumName = "A ordinary", updatedAt = Date(0))

    private class Repository(private val albums: List<Album>) : ReviewAlbumRepository {
        var loadCount = 0
        var result: Either<String, Unit> = Either.Right(Unit)
        val assignments = mutableListOf<Pair<String, String>>()

        override suspend fun loadAlbums(): Either<String, List<Album>> {
            loadCount++
            return Either.Right(albums)
        }

        override suspend fun addAsset(albumId: String, assetId: String): Either<String, Unit> {
            assignments += albumId to assetId
            return result
        }
    }

    @Test
    fun pinnedAndRecentlyUsedAlbumsAreFirstWithoutReloadingEveryClip() = runTest {
        val repo = Repository(listOf(ordinary, pinned))
        val vm = ReviewAlbumViewModel(repo)
        vm.open("clip-1")
        advanceUntilIdle()
        assertThat(vm.uiState.value.albums.map { it.id }).containsExactly("pinned", "ordinary").inOrder()
        vm.addToAlbum("ordinary")
        vm.addToAlbum("ordinary")
        advanceUntilIdle()
        assertThat(repo.assignments).containsExactly("ordinary" to "clip-1")
        assertThat(vm.uiState.value.savedAlbumName).isEqualTo(ordinary.albumName)
        vm.close()
        vm.open("clip-2")
        advanceUntilIdle()
        assertThat(vm.uiState.value.albums.map { it.id }).containsExactly("ordinary", "pinned").inOrder()
        assertThat(repo.loadCount).isEqualTo(1)
    }

    @Test
    fun permissionFailureKeepsTheCurrentClipAndAllowsRetry() = runTest {
        val repo = Repository(listOf(ordinary))
        repo.result = Either.Left("No permission")
        val vm = ReviewAlbumViewModel(repo)
        vm.open("clip-1")
        advanceUntilIdle()
        vm.addToAlbum("ordinary")
        advanceUntilIdle()
        assertThat(vm.uiState.value.assetId).isEqualTo("clip-1")
        assertThat(vm.uiState.value.savedAlbumName).isNull()
        assertThat(vm.uiState.value.isSaving).isFalse()
        assertThat(vm.uiState.value.error).isEqualTo("No permission")
        repo.result = Either.Right(Unit)
        vm.addToAlbum("ordinary")
        advanceUntilIdle()
        assertThat(vm.uiState.value.savedAlbumName).isEqualTo(ordinary.albumName)
    }

    @Test
    fun cancellingAndUnknownSelectedAlbumDoNotWriteAnything() = runTest {
        val repo = Repository(listOf(ordinary))
        val vm = ReviewAlbumViewModel(repo)
        vm.open("clip-1")
        advanceUntilIdle()
        vm.addToAlbum("unknown")
        vm.close()
        advanceUntilIdle()
        assertThat(repo.assignments).isEmpty()
        assertThat(vm.uiState.value.isOpen).isFalse()
    }
}
