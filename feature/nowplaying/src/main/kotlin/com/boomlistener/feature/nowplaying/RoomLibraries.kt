// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.boomlistener.core.designsystem.component.BoomListArtworkSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.boomlistener.core.designsystem.component.BoomArtwork
import com.boomlistener.core.designsystem.component.BoomAvatar
import com.boomlistener.core.designsystem.component.BoomIcons
import com.boomlistener.core.designsystem.component.BoomModalSheet
import com.boomlistener.core.designsystem.component.BoomSearchField
import com.boomlistener.core.designsystem.component.BoomUndoHost
import com.boomlistener.core.designsystem.component.BoomUndoSnackbarHost
import com.boomlistener.core.player.RoomCatalogEntry
import com.boomlistener.core.player.RoomPerson
import com.boomlistener.core.player.RoomPlayerState

/** A foto da pessoa, se ela já chegou (JPEG); a bolinha cai na inicial sem ela. */
@Composable
private fun rememberPhoto(person: RoomPerson) = remember(person.photo) {
    person.photo?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }
}

/** Uma bolinha de pessoa (foto ou inicial). */
@Composable
internal fun PersonAvatar(person: RoomPerson, size: Dp, modifier: Modifier = Modifier) {
    BoomAvatar(person.name, modifier = modifier, size = size, photo = rememberPhoto(person))
}

/**
 * As bolinhas da sala, uma sobre a metade da outra, com um anel da cor do fundo ([ring]) para separar. Depois de
 * [max] pessoas vem "+N". O anfitrião vem primeiro.
 */
@Composable
internal fun RoomAvatarStack(people: List<RoomPerson>, ring: Color, modifier: Modifier = Modifier, size: Dp = 28.dp, max: Int = 4) {
    val shown = people.take(max)
    val extra = people.size - shown.size
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(-(size / 2)), verticalAlignment = Alignment.CenterVertically) {
        shown.forEach { person ->
            Box(Modifier.background(ring, CircleShape).padding(2.dp)) { PersonAvatar(person, size) }
        }
        if (extra > 0) {
            Box(Modifier.background(ring, CircleShape).padding(2.dp)) {
                Box(
                    Modifier.size(size).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("+$extra", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** De onde vem a lista do painel "Biblioteca de …": de uma pessoa ou das músicas em comum. */
internal sealed interface LibrarySource {
    data class Person(val id: String) : LibrarySource
    data object Common : LibrarySource
}

/**
 * O mini painel que abre perto das bolinhas: "Em comum" e cada pessoa da sala (menos você, cuja biblioteca é o app
 * todo), com a contagem de músicas. Escolher uma abre [RoomLibrarySheet] pelo [onPick].
 */
@Composable
internal fun ExploreLibrariesMenu(expanded: Boolean, room: RoomPlayerState, onDismiss: () -> Unit, onPick: (LibrarySource) -> Unit) {
    val others = room.people.filter { !it.isSelf }
    // Cantos bem arredondados e um tom acima do fundo da fila (que tem a mesma cor do menu padrão), com sombra e fio de borda.
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            stringResource(R.string.feature_nowplaying_explore_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (others.isEmpty()) {
            Text(
                stringResource(R.string.feature_nowplaying_explore_alone),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            return@DropdownMenu
        }
        DropdownMenuItem(
            text = { MenuLine(stringResource(R.string.feature_nowplaying_explore_common), room.common.size) },
            leadingIcon = { Icon(BoomIcons.Group, contentDescription = null) },
            onClick = { onPick(LibrarySource.Common) },
        )
        others.forEach { person ->
            DropdownMenuItem(
                text = { MenuLine(person.name, room.catalog.count { it.ownerId == person.id }) },
                leadingIcon = { PersonAvatar(person, 24.dp) },
                onClick = { onPick(LibrarySource.Person(person.id)) },
            )
        }
    }
}

@Composable
private fun MenuLine(title: String, count: Int) {
    Column {
        Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            pluralStringResource(R.plurals.feature_nowplaying_explore_songs, count, count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * "Biblioteca de X": painel de baixo com a busca e as músicas da pessoa (ou as em comum). O "+" põe a música no fim da
 * fila da sala (a ordem ainda se muda no A seguir) e o painel continua aberto para pôr outras; as que já estão na fila
 * ficam marcadas. O aviso "Adicionada à fila · Desfazer" mora aqui dentro, porque o painel é outra janela.
 */
@Composable
internal fun RoomLibrarySheet(
    source: LibrarySource,
    room: RoomPlayerState,
    onAdd: (uri: String) -> Unit,
    onUndoAdd: (uri: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val person = (source as? LibrarySource.Person)?.let { s -> room.people.firstOrNull { it.id == s.id } }
    val entries: List<RoomCatalogEntry> = when (source) {
        LibrarySource.Common -> room.common
        is LibrarySource.Person -> room.catalog.filter { it.ownerId == source.id }
    }
    var query by remember { mutableStateOf("") }
    // O que já foi posto por aqui: a fila da sala leva um instante para chegar de volta.
    var added by remember { mutableStateOf(emptySet<String>()) }
    val queued = remember(room.items) { room.items.drop(1).map { it.item.uri }.toSet() }
    val shown = remember(entries, query) {
        val q = query.trim()
        if (q.isEmpty()) entries else entries.filter { it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) }
    }
    val scope = rememberCoroutineScope()
    val undoHost = remember { BoomUndoHost(scope) }
    val viewModel = nowPlayingViewModel()
    val listState = rememberLazyListState()
    val coverSizePx = with(LocalDensity.current) { BoomListArtworkSize.roundToPx() }
    // As capas das outras bibliotecas só chegam quando pedidas: pede as da parte da lista que está na tela.
    val firstVisible by remember { derivedStateOf { listState.firstVisibleItemIndex } }
    LaunchedEffect(shown, firstVisible) {
        val window = shown.drop(firstVisible).take(24).map { it.uri }
        if (window.isNotEmpty()) viewModel.requestRoomCovers(window)
    }
    val addedMessage = stringResource(R.string.feature_nowplaying_explore_added)
    val undoLabel = stringResource(R.string.feature_nowplaying_explore_undo)

    // A sala acabou (ou a pessoa saiu) com o painel aberto: fecha.
    if (!room.active || (source is LibrarySource.Person && person == null)) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    BoomModalSheet(onDismissRequest = onDismiss) {
        Box {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    if (person != null) PersonAvatar(person, 28.dp) else Icon(BoomIcons.Group, contentDescription = null)
                    Text(
                        text = if (person != null) stringResource(R.string.feature_nowplaying_explore_library_of, person.name)
                        else stringResource(R.string.feature_nowplaying_explore_common),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                BoomSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = stringResource(R.string.feature_nowplaying_explore_search),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
                if (shown.isEmpty()) {
                    Text(
                        stringResource(R.string.feature_nowplaying_explore_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
                LazyColumn(Modifier.weight(1f, fill = false), state = listState) {
                    items(shown, key = { it.ownerId + "|" + it.uri }) { entry ->
                        val inQueue = entry.uri in queued || entry.uri in added
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = { val art = rememberArtworkLoad(viewModel, entry.uri, coverSizePx); BoomArtwork(image = art.image, fallbackText = entry.title, loading = art.loading) },
                            headlineContent = { Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(
                                    if (entry.artist.isBlank()) entry.album else entry.artist,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = {
                                if (inQueue) {
                                    Icon(
                                        BoomIcons.Check,
                                        contentDescription = stringResource(R.string.feature_nowplaying_explore_in_queue),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    FilledTonalIconButton(
                                        onClick = {
                                            added = added + entry.uri
                                            onAdd(entry.uri)
                                            undoHost.show(addedMessage, undoLabel) {
                                                added = added - entry.uri
                                                onUndoAdd(entry.uri)
                                            }
                                        },
                                    ) {
                                        Icon(BoomIcons.Add, stringResource(R.string.feature_nowplaying_explore_add))
                                    }
                                }
                            },
                        )
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) { BoomUndoSnackbarHost(undoHost) }
        }
    }
}
