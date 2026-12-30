package nl.giejay.android.tv.immich.slider

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.giejay.android.tv.immich.api.model.Album
import java.util.Locale
import javax.inject.Inject

data class ReviewAlbumState(
    val assetId: String? = null,
    val albums: List<Album> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    val savedAlbumName: String? = null,
) {
    val isOpen: Boolean get() = assetId != null
}

private const val RECENT_ALBUM_LIMIT = 5

@HiltViewModel
class ReviewAlbumViewModel @Inject constructor(
    private val repository: ReviewAlbumRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ReviewAlbumState())
    val uiState = _uiState.asStateFlow()
    private var albums: List<Album>? = null
    private var recentAlbumIds: List<String> = emptyList()
    private var request: Job? = null

    fun open(assetId: String) {
        if (_uiState.value.isOpen) return
        _uiState.value = ReviewAlbumState(assetId = assetId)
        val cached = albums
        if (cached == null) loadAlbums() else _uiState.update { it.copy(albums = ordered(cached)) }
    }

    fun loadAlbums() {
        val assetId = _uiState.value.assetId ?: return
        if (_uiState.value.isSaving) return
        request?.cancel()
        _uiState.update { it.copy(isLoading = true, error = null) }
        request = viewModelScope.launch {
            repository.loadAlbums().fold(
                ifLeft = { error ->
                    _uiState.update { state ->
                        if (state.assetId == assetId) state.copy(isLoading = false, error = error) else state
                    }
                },
                ifRight = { values ->
                    albums = values
                    _uiState.update { state ->
                        if (state.assetId == assetId) state.copy(isLoading = false, albums = ordered(values)) else state
                    }
                },
            )
        }
    }

    fun addToAlbum(albumId: String) {
        val current = _uiState.value
        if (current.isLoading || current.isSaving || current.savedAlbumName != null) return
        val assetId = current.assetId
        val album = current.albums.firstOrNull { it.id == albumId }
        if (assetId == null || album == null) return
        _uiState.update { it.copy(isSaving = true, error = null) }
        request = viewModelScope.launch {
            repository.addAsset(albumId, assetId).fold(
                ifLeft = { error ->
                    _uiState.update { state ->
                        if (state.assetId == assetId) state.copy(isSaving = false, error = error) else state
                    }
                },
                ifRight = {
                    if (_uiState.value.assetId == assetId) {
                        recentAlbumIds = (listOf(albumId) + recentAlbumIds).distinct().take(RECENT_ALBUM_LIMIT)
                        _uiState.update { it.copy(isSaving = false, savedAlbumName = album.albumName) }
                    }
                },
            )
        }
    }

    fun close() {
        request?.cancel()
        _uiState.value = ReviewAlbumState()
    }

    private fun ordered(values: List<Album>): List<Album> = values.sortedWith(
        compareBy<Album> { recentAlbumIds.indexOf(it.id).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
            .thenByDescending { it.isPinned }
            .thenBy { it.albumName.lowercase(Locale.ROOT) },
    )
}
