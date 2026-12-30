package nl.giejay.android.tv.immich.slider

import arrow.core.Either
import nl.giejay.android.tv.immich.api.ApiClient
import nl.giejay.android.tv.immich.api.model.Album
import nl.giejay.android.tv.immich.shared.prefs.AppPreferences
import javax.inject.Inject
import javax.inject.Provider

interface ReviewAlbumRepository {
    suspend fun loadAlbums(): Either<String, List<Album>>
    suspend fun addAsset(albumId: String, assetId: String): Either<String, Unit>
}

class ImmichReviewAlbumRepository @Inject constructor(
    private val apiClientProvider: Provider<ApiClient>,
    private val preferences: AppPreferences,
) : ReviewAlbumRepository {
    override suspend fun loadAlbums(): Either<String, List<Album>> =
        if (preferences.isLoggedIn()) apiClientProvider.get().listAlbums() else Either.Left("Not signed in")

    override suspend fun addAsset(albumId: String, assetId: String): Either<String, Unit> =
        if (preferences.isLoggedIn()) apiClientProvider.get().addAssetToAlbum(albumId, assetId)
        else Either.Left("Not signed in")
}
