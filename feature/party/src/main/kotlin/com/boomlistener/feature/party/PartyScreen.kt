// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.party

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.designsystem.component.BoomCodeField
import com.boomlistener.core.designsystem.component.BoomIcons
import com.boomlistener.core.common.QrCode
import com.boomlistener.core.common.shareLink
import com.boomlistener.core.designsystem.component.BoomPageTitle
import com.boomlistener.core.designsystem.component.BoomQrCode
import com.boomlistener.core.designsystem.component.BoomScreenScaffold
import com.boomlistener.core.designsystem.component.BoomSearchField
import com.boomlistener.data.party.RoomFailure
import com.boomlistener.data.party.roomInviteLink
import com.boomlistener.data.party.RoomPerson
import com.boomlistener.data.party.RoomRequest
import com.boomlistener.data.party.RoomState

/** Ouvir junto: criar ou entrar numa sala, ver quem está nela e moderar. */
@Composable
internal fun PartyScreen(viewModel: PartyViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()

    BoomScreenScaffold(
        title = stringResource(R.string.feature_party_title),
        onBack = onBack,
        modifier = modifier,
        topBar = {},
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            BoomPageTitle(stringResource(R.string.feature_party_title), hasBack = true)
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (val current = state) {
                    RoomState.Idle -> EntryContent(viewModel, form, failure = null)
                    is RoomState.Failed -> EntryContent(viewModel, form, failure = current.reason)
                    is RoomState.Joining -> JoiningContent(current.code, onCancel = viewModel::leave)
                    is RoomState.Reconnecting -> ReconnectingContent(current, onLeave = viewModel::leave)
                    is RoomState.InRoom -> InRoomContent(current.code, viewModel, onLeave = viewModel::leave)
                    is RoomState.Hosting -> HostingContent(current, viewModel)
                }
            }
        }
    }
}

@Composable
private fun ExperimentalNote() {
    Text(
        stringResource(R.string.feature_party_experimental),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun EntryContent(viewModel: PartyViewModel, form: PartyForm, failure: RoomFailure?) {
    ExperimentalNote()
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        PartyTab.entries.forEachIndexed { index, tab ->
            SegmentedButton(
                selected = form.tab == tab,
                onClick = { viewModel.selectTab(tab) },
                shape = SegmentedButtonDefaults.itemShape(index, PartyTab.entries.size),
            ) {
                Text(stringResource(if (tab == PartyTab.Create) R.string.feature_party_tab_create else R.string.feature_party_tab_join))
            }
        }
    }
    if (form.tab == PartyTab.Join) {
        Text(
            stringResource(R.string.feature_party_code),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BoomCodeField(
            value = form.code,
            onValueChange = viewModel::setCode,
            label = stringResource(R.string.feature_party_code),
            isError = failure == RoomFailure.BadCode,
            onDone = viewModel::join,
        )
    }
    if (failure != null) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Row(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp)) {
                Text(
                    stringResource(failureText(failure)),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                )
                TextButton(onClick = viewModel::dismissFailure) { Text(stringResource(R.string.feature_party_err_dismiss)) }
            }
        }
    }
    Button(
        onClick = { if (form.tab == PartyTab.Create) viewModel.create() else viewModel.join() },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(if (form.tab == PartyTab.Create) R.string.feature_party_create_action else R.string.feature_party_join_action))
    }
    Text(stringResource(R.string.feature_party_how_title), style = MaterialTheme.typography.titleSmall)
    Text(
        stringResource(R.string.feature_party_how_text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun failureText(failure: RoomFailure): Int = when (failure) {
    RoomFailure.BadCode -> R.string.feature_party_err_bad_code
    RoomFailure.NotFound -> R.string.feature_party_err_not_found
    RoomFailure.Denied -> R.string.feature_party_err_denied
    RoomFailure.NoConnection -> R.string.feature_party_err_no_connection
    RoomFailure.Dropped -> R.string.feature_party_err_dropped
    RoomFailure.Removed -> R.string.feature_party_err_removed
}

@Composable
private fun JoiningContent(code: String, onCancel: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator()
        Text(stringResource(R.string.feature_party_joining, code), style = MaterialTheme.typography.bodyLarge)
    }
    OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.feature_party_cancel)) }
}

@Composable
private fun ReconnectingContent(room: RoomState.Reconnecting, onLeave: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator()
        Text(stringResource(R.string.feature_party_reconnecting, room.code, room.attempt, room.max), style = MaterialTheme.typography.bodyLarge)
    }
    OutlinedButton(onClick = onLeave, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.feature_party_leave)) }
}

@Composable
private fun InRoomContent(code: String, viewModel: PartyViewModel, onLeave: () -> Unit) {
    Text(stringResource(R.string.feature_party_in_room, code), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(R.string.feature_party_in_room_note),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    InviteSection(code)
    MusicSection(viewModel, canControl = false)
    OutlinedButton(onClick = onLeave, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.feature_party_leave)) }
}

@Composable
private fun HostingContent(room: RoomState.Hosting, viewModel: PartyViewModel) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.feature_party_host_code),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(room.code, style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { copyCode(context, room.code) }) { Text(stringResource(R.string.feature_party_copy)) }
                OutlinedButton(onClick = viewModel::resetCode) { Text(stringResource(R.string.feature_party_reset_code)) }
            }
        }
    }
    InviteSection(room.code)
    if (room.suggestNewCode) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
            Text(
                stringResource(R.string.feature_party_suggest_new_code),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
    if (room.requests.isNotEmpty()) {
        Text(stringResource(R.string.feature_party_requests), style = MaterialTheme.typography.titleSmall)
        room.requests.forEach { RequestRow(it, onAccept = { viewModel.approve(it.id) }, onDecline = { viewModel.deny(it.id) }) }
    }
    Text(stringResource(R.string.feature_party_people), style = MaterialTheme.typography.titleSmall)
    if (room.people.isEmpty()) {
        Text(
            stringResource(R.string.feature_party_nobody),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        room.people.forEach { PersonRow(it, onRemove = { viewModel.kick(it.id) }) }
    }
    MusicSection(viewModel, canControl = true)
    HorizontalDivider()
    ListItem(
        headlineContent = { Text(stringResource(R.string.feature_party_auto_accept)) },
        supportingContent = { Text(stringResource(R.string.feature_party_auto_accept_summary)) },
        trailingContent = { Switch(checked = room.autoAccept, onCheckedChange = viewModel::setAutoAccept) },
    )
    OutlinedButton(onClick = viewModel::leave, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.feature_party_leave)) }
}

@Composable
private fun RequestRow(request: RoomRequest, onAccept: () -> Unit, onDecline: () -> Unit) {
    ListItem(
        headlineContent = { Text(request.name.ifEmpty { request.id }) },
        trailingContent = {
            Row {
                TextButton(onClick = onDecline) { Text(stringResource(R.string.feature_party_decline)) }
                Button(onClick = onAccept) { Text(stringResource(R.string.feature_party_accept)) }
            }
        },
    )
}

@Composable
private fun PersonRow(person: RoomPerson, onRemove: () -> Unit) {
    val name = person.name.ifEmpty { person.id }
    ListItem(
        headlineContent = { Text(name) },
        supportingContent = {
            Text(stringResource(if (person.connected) R.string.feature_party_connected else R.string.feature_party_connecting))
        },
        trailingContent = {
            IconButton(onClick = onRemove) {
                Icon(BoomIcons.Close, contentDescription = stringResource(R.string.feature_party_remove, name))
            }
        },
    )
}

/** Compartilhar o link da sala e mostrar o QR para outro celular apontar a câmera (o app não usa a câmera). */
@Composable
private fun InviteSection(code: String) {
    val context = LocalContext.current
    val link = roomInviteLink(code) ?: return
    var showQr by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.feature_party_invite_title)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { context.shareLink(link, title) }) { Text(stringResource(R.string.feature_party_share_link)) }
        OutlinedButton(onClick = { showQr = !showQr }) {
            Text(stringResource(if (showQr) R.string.feature_party_hide_qr else R.string.feature_party_show_qr))
        }
    }
    if (showQr) {
        val matrix = remember(link) { QrCode.encode(link) }
        if (matrix != null) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BoomQrCode(
                    matrix = matrix,
                    description = stringResource(R.string.feature_party_qr_description, code),
                    modifier = Modifier.widthIn(max = 280.dp),
                )
                Text(
                    stringResource(R.string.feature_party_qr_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun copyCode(context: Context, code: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("room-code", code))
}

/** O que toca, a fila e as músicas de todos na sala; tocar numa música põe na fila. Só o anfitrião controla. */
@Composable
private fun MusicSection(viewModel: PartyViewModel, canControl: Boolean) {
    val catalog by viewModel.catalog.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val now by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()
    val roster by viewModel.roster.collectAsStateWithLifecycle()
    val you = stringResource(R.string.feature_party_you)
    val ownerName: (String) -> String = { id -> if (id == viewModel.selfId) you else roster[id].orEmpty() }

    HorizontalDivider()
    Text(stringResource(R.string.feature_party_music_title), style = MaterialTheme.typography.titleSmall)
    val current = now?.let { n -> catalog.firstOrNull { it.ownerId == n.ownerId && it.trackKey == n.trackKey } }
    if (current != null) {
        ListItem(
            headlineContent = { Text(current.title) },
            supportingContent = { Text(current.artist) },
            leadingContent = { OwnerDot(ownerName(current.ownerId).ifEmpty { current.ownerId }, current.ownerId) },
            overlineContent = { Text(stringResource(R.string.feature_party_now_playing)) },
            trailingContent = if (canControl) {
                {
                    Row {
                        IconButton(onClick = { if (now?.playing == true) viewModel.pause() else viewModel.resume() }) {
                            val playing = now?.playing == true
                            Icon(
                                if (playing) BoomIcons.Pause else BoomIcons.Play,
                                contentDescription = stringResource(if (playing) R.string.feature_party_pause else R.string.feature_party_resume),
                            )
                        }
                        IconButton(onClick = viewModel::skip) {
                            Icon(BoomIcons.SkipNext, contentDescription = stringResource(R.string.feature_party_skip))
                        }
                    }
                }
            } else null,
        )
    }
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
    val shown = viewModel.matches(catalog, form.search)
    if (shown.isEmpty()) {
        Text(
            stringResource(R.string.feature_party_catalog_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    shown.forEach { entry ->
        ListItem(
            headlineContent = { Text(entry.title, maxLines = 1) },
            supportingContent = { Text(entry.artist, maxLines = 1) },
            leadingContent = { OwnerDot(ownerName(entry.ownerId).ifEmpty { entry.ownerId }, entry.ownerId) },
            modifier = Modifier.clickable { viewModel.request(entry) },
        )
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
