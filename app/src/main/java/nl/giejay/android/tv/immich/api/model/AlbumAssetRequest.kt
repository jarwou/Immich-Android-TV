package nl.giejay.android.tv.immich.api.model

import kotlinx.serialization.Serializable

@Serializable
data class AlbumAssetRequest(val ids: List<String>)

@Serializable
data class AlbumAssetResult(
    val id: String,
    val success: Boolean,
    val error: String? = null,
    val errorMessage: String? = null,
)
