// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.discover

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.common.ExternalLinks
import com.boomlistener.core.common.openUrl
import com.boomlistener.core.common.shareLink
import com.boomlistener.core.designsystem.component.BoomArtwork
import com.boomlistener.core.designsystem.component.BoomLoading
import com.boomlistener.core.designsystem.component.BoomMenuAction
import com.boomlistener.core.designsystem.component.BoomMenuHeader
import com.boomlistener.core.designsystem.component.BoomMenuKind
import com.boomlistener.core.designsystem.component.BoomMoreMenu
import com.boomlistener.core.designsystem.component.BoomPageTitle
import com.boomlistener.core.designsystem.component.BoomPlaceholder
import com.boomlistener.core.designsystem.component.BoomScreenScaffold
import com.boomlistener.core.designsystem.component.BoomSearchField
import com.boomlistener.core.designsystem.component.clickableWithMenu
import com.boomlistener.core.model.ExternalArtist
import com.boomlistener.core.model.SearchAlbum
import com.boomlistener.core.model.SearchTrack

private const val MAX_ARTISTS = 4
private const val MAX_ALBUMS = 6
private const val MAX_TRACKS = 10

@Composable
internal fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    onOpenArtist: (artistName: String) -> Unit,
    onOpenAlbum: (albumId: Long, artistName: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val forYou by viewModel.forYou.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val context = LocalContext.current.applicationContext

    BoomScreenScaffold(
        title = stringResource(R.string.feature_discover_title),
        onBack = onBack,
        modifier = modifier,
        topBar = {},
    ) { padding ->
        LazyColumn(state = listState, contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item(key = "title") { BoomPageTitle(stringResource(R.string.feature_discover_title), hasBack = true) }
            item(key = "search") {
                BoomSearchField(
                    query = query,
                    onQueryChange = viewModel::setQuery,
                    placeholder = stringResource(R.string.feature_discover_search_hint),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            when (val current = state) {
                DiscoverState.Idle -> when (val mine = forYou) {
                    ForYouState.Loading -> item(key = "foryou-loading") { BoomLoading(Modifier.fillMaxWidth().height(200.dp)) }
                    ForYouState.Empty -> item(key = "idle") {
                        BoomPlaceholder(
                            title = stringResource(R.string.feature_discover_idle_title),
                            message = stringResource(R.string.feature_discover_idle_message),
                            modifier = Modifier.fillMaxWidth().height(320.dp),
                        )
                    }
                    is ForYouState.Ready -> forYouItems(mine, viewModel, context, onOpenArtist)
                }
                DiscoverState.Loading -> item(key = "loading") { BoomLoading(Modifier.fillMaxWidth().height(200.dp)) }
                DiscoverState.Failed -> item(key = "failed") {
                    BoomPlaceholder(
                        title = stringResource(R.string.feature_discover_failed_title),
                        message = stringResource(R.string.feature_discover_failed_message),
                        modifier = Modifier.fillMaxWidth().height(320.dp),
                    )
                }
                DiscoverState.NoResults -> item(key = "none") {
                    BoomPlaceholder(
                        title = stringResource(R.string.feature_discover_none_title),
                        message = stringResource(R.string.feature_discover_none_message),
                        modifier = Modifier.fillMaxWidth().height(320.dp),
                    )
                }
                is DiscoverState.Found -> found(current.results, viewModel, context, onOpenArtist, onOpenAlbum)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.forYouItems(
    mine: ForYouState.Ready,
    viewModel: DiscoverViewModel,
    context: Context,
    onOpenArtist: (String) -> Unit,
) {
    if (mine.artists.isNotEmpty()) {
        item(key = "h-foryou-artists") { SectionTitle(stringResource(R.string.feature_discover_for_you_artists)) }
        items(mine.artists, key = { "foryou-artist-${it.artist.id}" }) { suggestion ->
            ArtistRow(
                artist = suggestion.artist,
                viewModel = viewModel,
                supporting = stringResource(R.string.feature_discover_because, suggestion.becauseOf),
            ) { onOpenArtist(suggestion.artist.name) }
        }
    }
    if (mine.songs.isNotEmpty()) {
        item(key = "h-foryou-songs") { SectionTitle(stringResource(R.string.feature_discover_for_you_songs)) }
        items(mine.songs, key = { "foryou-track-${it.id}" }) { track ->
            TrackRow(track, viewModel, context, onOpenArtist = { onOpenArtist(track.artistName) })
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.found(
    results: DiscoverResults,
    viewModel: DiscoverViewModel,
    context: Context,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (Long, String) -> Unit,
) {
    if (results.artists.isNotEmpty()) {
        item(key = "h-artists") { SectionTitle(stringResource(R.string.feature_discover_artists)) }
        items(results.artists.take(MAX_ARTISTS), key = { "artist-${it.id}" }) { artist ->
            ArtistRow(artist, viewModel) { onOpenArtist(artist.name) }
        }
    }
    if (results.albums.isNotEmpty()) {
        item(key = "h-albums") { SectionTitle(stringResource(R.string.feature_discover_albums)) }
        items(results.albums.take(MAX_ALBUMS), key = { "album-${it.id}" }) { album ->
            AlbumRow(album, viewModel) { onOpenAlbum(album.id, album.artistName) }
        }
    }
    if (results.tracks.isNotEmpty()) {
        item(key = "h-tracks") { SectionTitle(stringResource(R.string.feature_discover_songs)) }
        items(results.tracks.take(MAX_TRACKS), key = { "track-${it.id}" }) { track ->
            TrackRow(track, viewModel, context, onOpenArtist = { onOpenArtist(track.artistName) })
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun ArtistRow(artist: ExternalArtist, viewModel: DiscoverViewModel, supporting: String? = null, onClick: () -> Unit) {
    val cover = rememberRemoteImage(viewModel, artist.pictureUrl)
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { BoomArtwork(image = cover, fallbackText = artist.name) },
        headlineContent = { Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = supporting?.let { text -> { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
    )
}

@Composable
private fun AlbumRow(album: SearchAlbum, viewModel: DiscoverViewModel, onClick: () -> Unit) {
    val cover = rememberRemoteImage(viewModel, album.coverUrl)
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { BoomArtwork(image = cover, fallbackText = album.title) },
        headlineContent = { Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(album.artistName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

@Composable
private fun TrackRow(track: SearchTrack, viewModel: DiscoverViewModel, context: Context, onOpenArtist: () -> Unit) {
    val cover = rememberRemoteImage(viewModel, track.coverUrl)
    val scope = rememberCoroutineScope()
    val menuOpen = remember { mutableStateOf(false) }
    ListItem(
        // Tocar na linha abre o menu: o app não toca nada de fora, as saídas estão todas ali.
        modifier = Modifier.clickableWithMenu(menuOpen) { menuOpen.value = true },
        leadingContent = { BoomArtwork(image = cover, fallbackText = track.title) },
        headlineContent = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                listOfNotNull(track.artistName.takeIf { it.isNotBlank() }, track.albumTitle).joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                BoomMoreMenu(
                    actions = listOfNotNull(
                        track.artistName.takeIf { it.isNotBlank() }?.let {
                            BoomMenuAction(stringResource(R.string.feature_discover_go_to_artist), kind = BoomMenuKind.GoToArtist, onClick = onOpenArtist)
                        },
                    ),
                    onShare = { context.shareLink(viewModel.shareUrl(track.title, track.artistName), track.title) },
                    onYoutubeMusic = { context.openUrl(ExternalLinks.youtubeMusicSearch(track.title, track.artistName)) },
                    onDeezer = track.link?.let { link -> { context.openUrl(link) } },
                    header = BoomMenuHeader(track.title, track.artistName, cover),
                    openState = menuOpen,
                )
            }
        },
    )
}

@Composable
private fun rememberRemoteImage(viewModel: DiscoverViewModel, url: String?): ImageBitmap? {
    val px = with(LocalDensity.current) { 56.dp.roundToPx() }
    val image by produceState<ImageBitmap?>(initialValue = null, url, px) {
        value = url?.let { viewModel.remoteImage(it, px)?.asImageBitmap() }
    }
    return image
}
