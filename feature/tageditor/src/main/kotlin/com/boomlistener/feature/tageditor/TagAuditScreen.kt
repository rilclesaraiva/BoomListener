// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import com.boomlistener.core.designsystem.component.BoomArtwork
import com.boomlistener.core.designsystem.component.rememberMemoryImage
import com.boomlistener.core.designsystem.component.BoomSelectableArtwork
import com.boomlistener.core.designsystem.component.BoomListArtworkSize
import com.boomlistener.core.designsystem.component.BoomModalSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.designsystem.component.BoomPageTitle
import com.boomlistener.core.designsystem.component.BoomScreenScaffold
import com.boomlistener.core.designsystem.component.BoomSettingsItem
import com.boomlistener.core.designsystem.component.BoomSettingsSection
import com.boomlistener.data.library.DuplicateGroup
import com.boomlistener.data.tags.TagGap

@Composable
private fun TagGap.label(): String = stringResource(
    when (this) {
        TagGap.Artist -> R.string.feature_tageditor_audit_gap_artist
        TagGap.Album -> R.string.feature_tageditor_audit_gap_album
        TagGap.Year -> R.string.feature_tageditor_audit_gap_year
        TagGap.Genre -> R.string.feature_tageditor_audit_gap_genre
        TagGap.TrackNumber -> R.string.feature_tageditor_audit_gap_track
        TagGap.AlbumArtist -> R.string.feature_tageditor_audit_gap_album_artist
        TagGap.Cover -> R.string.feature_tageditor_audit_gap_cover
        TagGap.Lyrics -> R.string.feature_tageditor_audit_gap_lyrics
    },
)

/**
 * Escaneamento de tags (Ajustes → Biblioteca): lê a biblioteca, mostra quantas
 * músicas não têm cada coisa e leva ao editor em sequência.
 */
@Composable
internal fun TagAuditScreen(
    viewModel: TagAuditViewModel,
    onBack: () -> Unit,
    onEditTracks: (List<String>) -> Unit,
    onAutoFix: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // A lista aberta (guardada pelo nome: sobrevive a girar a tela).
    var openName by rememberSaveable { mutableStateOf<String?>(null) }
    val open = TagGap.entries.firstOrNull { it.name == openName }?.takeIf { it in state.found }

    // Ao voltar do editor, as músicas que foram abertas são lidas de novo.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Também as gravadas pelas cartas automáticas.
                viewModel.markEdited(AutoCardsSession.drainWritten())
                viewModel.refreshEdited()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A lista de músicas repetidas aberta (separada das lacunas, que são por tag).
    var showDuplicates by rememberSaveable { mutableStateOf(false) }
    // Cópias marcadas para apagar (guardadas pelo endereço; sobrevivem a girar a tela).
    var marked by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val deleteSongs = rememberSongsDeleter { uris ->
        marked = marked - uris.toSet()
        viewModel.onDeleted(uris)
    }
    // Marcadas que sumiram (apagadas ou fora de grupo) não contam mais.
    val existing = state.duplicates.flatMap { group -> group.tracks.map { it.uri } }.toSet()
    val markedNow = marked.filter { it in existing }
    val duplicatesOpen = showDuplicates && state.duplicates.isNotEmpty()

    BackHandler(enabled = open != null || duplicatesOpen) {
        if (duplicatesOpen && markedNow.isNotEmpty()) {
            marked = emptyList() // o primeiro "voltar" só desmarca
        } else {
            openName = null
            showDuplicates = false
        }
    }

    val title = when {
        duplicatesOpen -> stringResource(R.string.feature_tageditor_audit_duplicates_title)
        else -> open?.label() ?: stringResource(R.string.feature_tageditor_audit_title)
    }
    BoomScreenScaffold(
        title = title,
        onBack = {
            if (open != null || duplicatesOpen) {
                openName = null
                showDuplicates = false
            } else {
                onBack()
            }
        },
        modifier = modifier,
        topBar = {},
    ) { padding ->
      Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = padding) {
            item(key = "pageTitle") { BoomPageTitle(title, hasBack = true, large = true) }
            if (duplicatesOpen) {
                duplicatesList(
                    groups = state.duplicates,
                    marked = markedNow.toSet(),
                    onToggle = { uri -> marked = if (uri in markedNow) markedNow - uri else markedNow + uri },
                    onAskDelete = { confirmDelete = true },
                    loadArtwork = viewModel::artwork,
                    onOpenGroup = { group ->
                        val uris = group.tracks.map { it.uri }
                        viewModel.markEdited(uris)
                        onEditTracks(uris)
                    },
                )
            } else if (open == null) {
                overview(
                    state,
                    onScan = viewModel::scan,
                    onOpen = { openName = it.name },
                    onOpenDuplicates = { showDuplicates = true },
                    onAutoFix = { songs ->
                        AutoCardsSession.start(songs)
                        onAutoFix()
                    },
                )
            } else {
                val songs = state.found[open].orEmpty()
                if (songs.size > 1) {
                    item(key = "editAll") {
                        FilledTonalButton(
                            onClick = {
                                viewModel.markEdited(songs.map { it.uri })
                                onEditTracks(songs.map { it.uri })
                            },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        ) { Text(stringResource(R.string.feature_tageditor_audit_edit_all, songs.size)) }
                    }
                }
                items(songs, key = { it.uri }) { song ->
                    val sizePx = with(androidx.compose.ui.platform.LocalDensity.current) { BoomListArtworkSize.roundToPx() }
                    val artwork = rememberMemoryImage("cover:${song.uri}@$sizePx") { viewModel.artwork(song.uri, sizePx) }
                    ListItem(
                        leadingContent = { BoomArtwork(image = artwork, fallbackText = song.title, fallbackIcon = true) },
                        headlineContent = { Text(song.title, maxLines = 1) },
                        supportingContent = { Text(song.artist.orEmpty(), maxLines = 1) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            // Abre esta e segue pelas seguintes da lista.
                            val rest = songs.dropWhile { it.uri != song.uri }.map { it.uri }
                            viewModel.markEdited(rest)
                            onEditTracks(rest)
                        },
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
        // Aviso discreto no rodapé (só na visão geral; a lista de músicas usa a tela toda).
        if (open == null && !duplicatesOpen) {
            Text(
                stringResource(R.string.feature_tageditor_audit_experimental),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 32.dp, end = 32.dp, bottom = padding.calculateBottomPadding() + 16.dp),
            )
        }
      }
    }

    if (confirmDelete && markedNow.isNotEmpty()) {
        BoomModalSheet(onDismissRequest = { confirmDelete = false }) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    pluralStringResource(R.plurals.feature_tageditor_dup_delete_title, markedNow.size, markedNow.size),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    stringResource(R.string.feature_tageditor_dup_delete_message),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        confirmDelete = false
                        deleteSongs(markedNow)
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) { Text(stringResource(R.string.feature_tageditor_dup_delete_confirm)) }
                TextButton(onClick = { confirmDelete = false }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.feature_tageditor_dup_delete_cancel))
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.overview(
    state: TagAuditState,
    onScan: () -> Unit,
    onOpen: (TagGap) -> Unit,
    onOpenDuplicates: () -> Unit,
    onAutoFix: (List<AuditSong>) -> Unit,
) {
    item(key = "intro") {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(R.string.feature_tageditor_audit_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (state.phase) {
                ScanPhase.Idle -> Button(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.feature_tageditor_audit_scan))
                }
                ScanPhase.Scanning -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(
                        progress = { if (state.total == 0) 0f else state.scanned.toFloat() / state.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.feature_tageditor_audit_progress, state.scanned, state.total),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                ScanPhase.Done -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        pluralStringResource(R.plurals.feature_tageditor_audit_summary, state.scanned, state.scanned),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (state.unreadable > 0) {
                        Text(
                            pluralStringResource(R.plurals.feature_tageditor_audit_unreadable, state.unreadable, state.unreadable),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.feature_tageditor_audit_rescan))
                    }
                }
            }
        }
    }
    if (state.phase == ScanPhase.Done) {
        if (state.found.isEmpty()) {
            item(key = "allGood") {
                Text(
                    stringResource(R.string.feature_tageditor_audit_all_good),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )
            }
        } else {
            item(key = "autoFix") {
                // As músicas a que falta alguma coisa, sem repetir (cada uma uma vez só).
                val songs = state.found.values.flatten().distinctBy { it.uri }
                Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onAutoFix(songs) }, modifier = Modifier.fillMaxWidth()) {
                        Text(pluralStringResource(R.plurals.feature_tageditor_audit_auto_button, songs.size, songs.size))
                    }
                    Text(
                        stringResource(R.string.feature_tageditor_audit_auto_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item(key = "gaps") {
                BoomSettingsSection(title = null) {
                    state.found.forEach { (gap, songs) ->
                        BoomSettingsItem(
                            icon = null,
                            title = gap.label(),
                            onClick = { onOpen(gap) },
                            trailing = { Text(songs.size.toString(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 4.dp), color = MaterialTheme.colorScheme.primary) },
                        )
                    }
                }
            }
        }
        if (state.duplicates.isNotEmpty()) {
            item(key = "duplicates") {
                BoomSettingsSection(title = null) {
                    BoomSettingsItem(
                        icon = null,
                        title = stringResource(R.string.feature_tageditor_audit_duplicates_title),
                        onClick = onOpenDuplicates,
                        trailing = { Text(state.duplicates.size.toString(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 4.dp), color = MaterialTheme.colorScheme.primary) },
                    )
                }
            }
        }
    }
}

/**
 * Grupos de músicas que parecem repetidas, com a capa de cada uma (como na lista da biblioteca): tocar na
 * capa marca a cópia; com alguma marcada, tocar na linha também marca e o botão apaga as marcadas.
 * Sem marcar nada, tocar na linha abre o grupo no editor de tags para comparar.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.duplicatesList(
    groups: List<DuplicateGroup>,
    marked: Set<String>,
    onToggle: (String) -> Unit,
    onAskDelete: () -> Unit,
    loadArtwork: suspend (String, Int) -> android.graphics.Bitmap?,
    onOpenGroup: (DuplicateGroup) -> Unit,
) {
    item(key = "dupHint") {
        Text(
            stringResource(R.string.feature_tageditor_audit_duplicates_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
    }
    if (marked.isNotEmpty()) {
        item(key = "dupDelete") {
            Button(
                onClick = onAskDelete,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text(pluralStringResource(R.plurals.feature_tageditor_dup_delete, marked.size, marked.size)) }
        }
    }
    groups.forEachIndexed { index, group ->
        item(key = "dupHeader$index") {
            Text(
                pluralStringResource(R.plurals.feature_tageditor_audit_duplicates_copies, group.tracks.size, group.tracks.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp),
            )
        }
        items(group.tracks, key = { "dup$index-${it.id}" }) { track ->
            val isMarked = track.uri in marked
            val sizePx = with(androidx.compose.ui.platform.LocalDensity.current) { BoomListArtworkSize.roundToPx() }
            val artwork = rememberMemoryImage("cover:${track.uri}@$sizePx") { loadArtwork(track.uri, sizePx) }
            ListItem(
                leadingContent = {
                    BoomSelectableArtwork(
                        image = artwork,
                        fallbackText = track.title,
                        selected = isMarked,
                        onToggle = { onToggle(track.uri) },
                        fallbackIcon = true,
                    )
                },
                headlineContent = { Text(track.title, maxLines = 1) },
                supportingContent = {
                    val seconds = track.durationMs / 1000
                    val length = "%d:%02d".format(seconds / 60, seconds % 60)
                    Text(listOfNotNull(track.artist, track.album, length).joinToString(" · "), maxLines = 1)
                },
                colors = ListItemDefaults.colors(
                    containerColor = if (isMarked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                ),
                modifier = Modifier.clickable { if (marked.isNotEmpty()) onToggle(track.uri) else onOpenGroup(group) },
            )
        }
    }
}
