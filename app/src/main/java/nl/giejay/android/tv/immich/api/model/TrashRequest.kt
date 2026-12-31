package nl.giejay.android.tv.immich.api.model

import kotlinx.serialization.Serializable

@Serializable
data class TrashFeature(val trash: Boolean = false)

/** No constructor permits the caller to request permanent deletion. */
@Serializable
class MoveAssetToTrashRequest private constructor(val ids: List<String>, private val force: Boolean) {
    constructor(assetId: String) : this(listOf(assetId), false)
}
