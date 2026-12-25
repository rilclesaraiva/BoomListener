// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.party

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.designsystem.component.BoomPageTitle
import com.boomlistener.core.designsystem.component.BoomScreenScaffold
import com.boomlistener.core.designsystem.component.BoomSearchField

/**
 * Músicas de todos na sala, com a bolinha de quem tem cada uma; tocar numa põe na fila.
 * A fila em si (ordem, pular, pausar) fica no player, que se adapta quando há sala.
 */
@Composable
internal fun RoomMusicScreen(viewModel: PartyViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val catalog by viewModel.catalog.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()
    val roster by viewModel.roster.collectAsStateWithLifecycle()
    val you = stringResource(R.string.feature_party_you)
    val ownerName: (String) -> String = { id -> if (id == viewModel.selfId) you else roster[id].orEmpty() }
    val shown = viewModel.matches(catalog, form.search)

    BoomScreenScaffold(
        title = stringResource(R.string.feature_party_music_title),
        onBack = onBack,
        modifier = modifier,
        topBar = {},
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item(key = "title") { BoomPageTitle(stringResource(R.string.feature_party_music_title), hasBack = true) }
            item(key = "search") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (queue.isNotEmpty()) {
                        Text(
                            stringResource(R.string.feature_party_queue_count, queue.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    BoomSearchField(
                        query = form.search,
                        onQueryChange = viewModel::setSearch,
                        placeholder = stringResource(R.string.feature_party_search_hint),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            // "Em comum": só sem busca (com busca digitada, a lista de baixo já filtra tudo).
            val common = if (form.search.isBlank()) viewModel.common(catalog) else emptyList()
            if (common.isNotEmpty()) {
                item(key = "commonTitle") {
                    Text(
                        stringResource(R.string.feature_party_common_title),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                    )
                }
                items(common, key = { "c|${it.pick.ownerId}|${it.pick.trackKey}" }) { track ->
                    ListItem(
                        headlineContent = { Text(track.pick.title, maxLines = 1) },
                        supportingContent = {
                            Text(
                                stringResource(R.string.feature_party_common_count, track.owners.size) + " • " + track.pick.artist,
                                maxLines = 1,
                            )
                        },
                        leadingContent = { OwnerDot(ownerName(track.pick.ownerId).ifEmpty { track.pick.ownerId }, track.pick.ownerId) },
                        modifier = Modifier.clickable { viewModel.request(track.pick) },
                    )
                }
                item(key = "allTitle") {
                    Text(
                        stringResource(R.string.feature_party_all_songs),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                    )
                }
            }
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.feature_party_catalog_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(shown, key = { "${it.ownerId}|${it.trackKey}" }) { entry ->
                ListItem(
                    headlineContent = { Text(entry.title, maxLines = 1) },
                    supportingContent = { Text(entry.artist, maxLines = 1) },
                    leadingContent = { OwnerDot(ownerName(entry.ownerId).ifEmpty { entry.ownerId }, entry.ownerId) },
                    modifier = Modifier.clickable { viewModel.request(entry) },
                )
            }
        }
    }
}

/** Bolinha de quem tem a música: a inicial do nome, numa cor que depende da pessoa. */
@Composable
private fun OwnerDot(name: String, id: String) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when ((id.hashCode() and Int.MAX_VALUE) % 3) {
        0 -> scheme.primaryContainer to scheme.onPrimaryContainer
        1 -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Surface(shape = CircleShape, color = container, contentColor = content, modifier = Modifier.size(32.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.labelLarge)
        }
    }
}
