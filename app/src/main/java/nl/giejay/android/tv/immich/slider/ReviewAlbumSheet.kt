package nl.giejay.android.tv.immich.slider

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.giejay.android.tv.immich.R
import nl.giejay.android.tv.immich.api.model.Album
import nl.giejay.android.tv.immich.ui.components.TvPillButton
import nl.giejay.android.tv.immich.ui.components.TvSearchField
import nl.giejay.android.tv.immich.ui.components.TvLoadingState
import nl.giejay.android.tv.immich.ui.theme.ImmichTheme

private val REVIEW_WIDTH = 360.dp
private const val REVIEW_SCRIM_ALPHA = 0.45f

@Composable
internal fun ReviewAlbumSheet(
    state: ReviewAlbumState,
    onSelect: (String) -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    if (!state.isOpen) return
    val colors = ImmichTheme.colors
    val spacing = ImmichTheme.spacing
    var query by remember(state.assetId) { mutableStateOf("") }
    val firstAlbum = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    val filtered = remember(state.albums, query) {
        state.albums.filter { it.albumName.contains(query.trim(), ignoreCase = true) }
    }
    BackHandler { if (!state.isSaving) onCancel() }
    LaunchedEffect(state.assetId, state.isLoading, state.isSaving) {
        if (state.isSaving) return@LaunchedEffect
        withFrameNanos { }
        runCatching { if (filtered.isEmpty()) cancel.requestFocus() else firstAlbum.requestFocus() }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(colors.scrim.copy(alpha = REVIEW_SCRIM_ALPHA))
            .testTag("review_album_sheet"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier.padding(spacing.md).width(REVIEW_WIDTH).fillMaxHeight()
                .clip(ImmichTheme.shapes.card).background(colors.surface).padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(
                stringResource(R.string.review_album_title),
                style = ImmichTheme.typography.title,
                color = colors.onSurface,
            )
            Text(
                stringResource(R.string.review_album_hint),
                style = ImmichTheme.typography.caption,
                color = colors.muted,
            )
            if (!state.isSaving && state.albums.isNotEmpty()) {
                TvSearchField(query, { query = it }, stringResource(R.string.review_album_search))
            }
            state.error?.let {
                Text(it, style = ImmichTheme.typography.caption, color = colors.danger)
                if (state.albums.isEmpty()) TvPillButton(stringResource(R.string.retry), onClick = onRetry)
            }
            ReviewAlbumList(state, filtered, firstAlbum, onSelect, Modifier.weight(1f).fillMaxWidth())
            TvPillButton(
                label = stringResource(R.string.review_album_cancel),
                onClick = onCancel,
                enabled = !state.isSaving,
                modifier = Modifier.focusRequester(cancel).testTag("review_album_cancel"),
            )
        }
    }
}

@Composable
private fun ReviewAlbumList(
    state: ReviewAlbumState,
    filtered: List<Album>,
    firstAlbum: FocusRequester,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ImmichTheme.colors
    Box(modifier = modifier) {
        when {
            state.isLoading || state.isSaving -> TvLoadingState()
            filtered.isEmpty() -> Text(
                stringResource(R.string.review_album_empty),
                style = ImmichTheme.typography.body, color = colors.muted,
            )
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(ImmichTheme.spacing.xs)) {
                itemsIndexed(filtered, key = { _, album -> album.id }) { index, album ->
                    val focus = if (index == 0) Modifier.focusRequester(firstAlbum) else Modifier
                    TvPillButton(
                        label = album.albumName,
                        onClick = { onSelect(album.id) },
                        modifier = focus.fillMaxWidth().testTag("review_album_${album.id}"),
                    )
                }
            }
        }
    }
}
