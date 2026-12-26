// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import com.boomlistener.core.designsystem.component.BoomAddToPlaylistPage
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.alpha
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.designsystem.component.BoomAvatar
import com.boomlistener.core.designsystem.component.BoomQueueSwipe
import com.boomlistener.core.designsystem.component.BoomSwipeActions
import com.boomlistener.core.designsystem.component.BoomUndoHost
import com.boomlistener.core.designsystem.component.BoomUndoSnackbarHost
import com.boomlistener.core.designsystem.component.LocalBoomUndoHost
import com.boomlistener.core.designsystem.component.rememberQueueSwipeAction
import com.boomlistener.core.designsystem.component.BoomArtwork
import com.boomlistener.core.designsystem.component.BoomFastScroller
import com.boomlistener.core.designsystem.component.BoomIcons
import com.boomlistener.core.designsystem.component.BoomListArtworkSize
import com.boomlistener.core.designsystem.component.BoomMenuAction
import com.boomlistener.core.designsystem.component.BoomMenuHeader
import com.boomlistener.core.designsystem.component.BoomMenuKind
import com.boomlistener.core.designsystem.component.BoomMoreMenu
import com.boomlistener.core.designsystem.component.clickableWithMenu
import com.boomlistener.core.designsystem.component.trackPress
import com.boomlistener.core.player.QueueEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * A fila de reprodução, que sobe por cima do player. Fecha puxando o topo
 * para baixo, com a seta ou com o "voltar" do sistema (que, com a fila
 * aberta, fecha só a fila e não o player).
 */
@Composable
internal fun QueuePanel(
    // Só o que a fila usa, e não o PlaybackState inteiro: tocando, ele muda a
    // cada meio segundo (a posição da música), e a fila se recompunha junto no
    // meio da rolagem, o que abria um vão vazio no fim da lista.
    queue: List<QueueEntry>,
    queueIndex: Int,
    queueSize: Int,
    queueState: PlayerSheetState,
    viewModel: NowPlayingViewModel,
    onOpenArtist: (String) -> Unit,
    onEditTags: (String) -> Unit,
    onDelete: (uri: String, title: String) -> Unit,
) {
    PredictiveBackHandler(enabled = queueState.isExpanded) { backEvents ->
        try {
            backEvents.collect { event -> queueState.snapTo(1f - event.progress * 0.35f) }
            queueState.collapse()
        } catch (cancelled: CancellationException) {
            queueState.expand()
            throw cancelled
        }
    }

    if (!queueState.isVisible) return

    val heightPx = queueState.screenHeightPx
    val listState = rememberLazyListState()
    val room by viewModel.room.collectAsStateWithLifecycle()
    val inRoom = room.active
    // Sem sala, tudo é seu; na sala, mexer na ordem e tirar músicas depende de quem a pessoa é (ver controlDecision).
    val canReorder = !inRoom || room.canControl
    var exploreMenu by remember { mutableStateOf(false) }
    var exploring by remember { mutableStateOf<LibrarySource?>(null) }
    exploring?.let { source ->
        RoomLibrarySheet(
            source = source,
            room = room,
            onAdd = viewModel::addToRoom,
            onUndoAdd = viewModel::undoAddToRoom,
            onDismiss = { exploring = null },
        )
    }
    val undoScope = rememberCoroutineScope()
    val undoHost = remember { BoomUndoHost(undoScope) }

    // Cópia local da fila: enquanto o dedo arrasta uma música, a lista muda na
    // hora aqui na tela, e o player só recebe a mudança ao soltar.
    var localQueue by remember { mutableStateOf(queue) }
    var dragging by remember { mutableStateOf(false) }
    var dragStartPosition by remember { mutableIntStateOf(-1) }
    // Ordem que a tela mostra por um tempo depois que o dedo soltou. Nesse
    // tempo, fila com outra ordem é ignorada: o player confirma a ordem nova,
    // mas às vezes ainda chega um aviso atrasado com a de antes (depois da
    // confirmação), e a música piscava no lugar antigo.
    var pendingOrder by remember { mutableStateOf<List<String>?>(null) }
    val latestQueue by rememberUpdatedState(queue)
    LaunchedEffect(queue) {
        if (dragging) return@LaunchedEffect
        val pending = pendingOrder
        if (pending != null && !sameOrder(queue, pending)) return@LaunchedEffect
        localQueue = queue
    }
    // Passado o tempo, vale a fila do player (se ela mudou por outro motivo).
    LaunchedEffect(pendingOrder) {
        if (pendingOrder == null) return@LaunchedEffect
        delay(PENDING_ORDER_HOLD_MS)
        pendingOrder = null
        localQueue = latestQueue
    }

    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        com.boomlistener.core.common.DiagnosticLog.log("fila", "moveu ${from.index} -> ${to.index} (tam=${localQueue.size})")
        if (from.index in localQueue.indices && to.index in localQueue.indices) {
            localQueue = localQueue.toMutableList().apply { add(to.index, removeAt(from.index)) }
        }
    }
    // A música que toca, pela identidade (key), tirada da mesma fila que o
    // player mandou junto com queueIndex. Comparar a posição (index) com a
    // cópia local errava por um quadro depois de mover uma música por cima da
    // que toca (a posição dela muda), e o destaque piscava na vizinha.
    val currentKey = queue.firstOrNull { it.index == queueIndex }?.key
    val currentPosition = localQueue.indexOfFirst { it.key == currentKey }
    // Posição atual no player de uma música da tela (a cópia local pode estar
    // um instante atrasada depois de mover).
    fun playerIndexOf(entry: QueueEntry): Int = latestQueue.firstOrNull { it.key == entry.key }?.index ?: entry.index

    // Ao abrir, a lista já começa na música que está tocando.
    LaunchedEffect(queueState.isExpanded) {
        if (queueState.isExpanded && currentPosition >= 0) listState.scrollToItem(currentPosition)
    }

    // Fundo escurecido, como nos outros painéis: segura todo toque no player
    // por trás (tocar nele fecha a fila).
    val scrim = MaterialTheme.colorScheme.scrim
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(scrim, alpha = ScrimAlpha * queueState.progress.coerceIn(0f, 1f)) }
            .pointerInput(Unit) { detectTapGestures { queueState.collapse() } },
    )

    CompositionLocalProvider(LocalBoomUndoHost provides undoHost) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 48.dp)
            // A mola da abertura passa um pouco do fim; o painel não sobe além
            // do lugar dele (sobraria um vão vazio embaixo).
            .graphicsLayer { translationY = (1f - queueState.progress).coerceAtLeast(0f) * heightPx },
    ) {
        Column {
            // Cabeçalho: puxar para baixo fecha a fila.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .draggable(
                        state = rememberDraggableState { delta -> queueState.dragBy(-delta) },
                        orientation = Orientation.Vertical,
                        onDragStopped = { velocity -> queueState.settle(-velocity) },
                    )
                    .padding(top = 12.dp),
            ) {
                DragHandle()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.feature_nowplaying_up_next),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        // Posição na fila ("9 de 72"), que antes ficava no topo do player.
                        Text(
                            text = if (inRoom) {
                                stringResource(R.string.feature_nowplaying_room_queue, (queueSize - 1).coerceAtLeast(0))
                            } else if (queueSize > 0) {
                                stringResource(R.string.feature_nowplaying_queue_position, queueIndex + 1, queueSize)
                            } else {
                                stringResource(R.string.feature_nowplaying_reorder)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // Na sala: as bolinhas de quem está nela abrem "Explorar bibliotecas".
                    if (inRoom && room.people.isNotEmpty()) {
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClickLabel = stringResource(R.string.feature_nowplaying_explore_title)) { exploreMenu = true }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                RoomAvatarStack(room.people, ring = MaterialTheme.colorScheme.surfaceContainer)
                                Icon(BoomIcons.Collapse, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            ExploreLibrariesMenu(
                                expanded = exploreMenu,
                                room = room,
                                onDismiss = { exploreMenu = false },
                                onPick = { exploreMenu = false; exploring = it },
                            )
                        }
                    }
                    IconButton(onClick = queueState::collapse) {
                        Icon(BoomIcons.Collapse, stringResource(R.string.feature_nowplaying_queue_close))
                    }
                }
            }

            Box(Modifier.weight(1f)) {
            // Sem esticar além da primeira e da última música: o fim da fila é o fim.
            LazyColumn(state = listState, overscrollEffect = null, modifier = Modifier.fillMaxSize()) {
                items(localQueue, key = { it.key }) { entry ->
                    ReorderableItem(reorderState, key = entry.key) { isDragging ->
                        val isCurrent = entry.key == currentKey
                        // Música de outra pessoa da sala (o endereço dela não vale neste aparelho).
                        val isOthers = entry.item.uri.startsWith("party:")
                        val removable = !isCurrent && canReorder
                        val removeSwipe = rememberQueueSwipeAction(
                            kind = BoomQueueSwipe.RemoveFromQueue,
                            onTriggered = { viewModel.removeQueueItem(playerIndexOf(entry)) },
                            onUndo = { viewModel.undoQueueChange() },
                        )
                        Surface(shadowElevation = if (isDragging) 8.dp else 0.dp) {
                          BoomSwipeActions(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            enabled = removable && !dragging,
                            endToStart = removeSwipe,
                          ) {
                            QueueRow(
                                entry = entry,
                                isCurrent = isCurrent,
                                inRoom = inRoom,
                                people = room.people,
                                viewModel = viewModel,
                                onClick = { viewModel.playQueueItem(playerIndexOf(entry)) },
                                // Puxador ao lado da capa: segurar e arrastar
                                // move a música para qualquer ponto da fila.
                                dragHandle = {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .longPressDraggableHandle(
                                                enabled = canReorder,
                                                onDragStarted = {
                                                    com.boomlistener.core.common.DiagnosticLog.log("fila", "arraste começou: ${entry.item.title} pos=${localQueue.indexOfFirst { it.key == entry.key }} canReorder=$canReorder")
                                                    dragging = true
                                                    dragStartPosition = localQueue.indexOfFirst { it.key == entry.key }
                                                },
                                                onDragStopped = {
                                                    com.boomlistener.core.common.DiagnosticLog.log("fila", "arraste terminou: ${entry.item.title}")
                                                    dragging = false
                                                    val end = localQueue.indexOfFirst { it.key == entry.key }
                                                    if (dragStartPosition >= 0 && end >= 0 && dragStartPosition != end) {
                                                        // A fila na tela é a ordem real do player.
                                                        pendingOrder = localQueue.map { it.key }
                                                        viewModel.moveQueueItem(dragStartPosition, end)
                                                    }
                                                },
                                            ),
                                    ) {
                                        Icon(
                                            BoomIcons.DragHandle,
                                            stringResource(R.string.feature_nowplaying_reorder),
                                            modifier = Modifier.alpha(if (canReorder) 1f else 0.38f),
                                        )
                                    }
                                },
                                // Toda música tem o menu (a que toca também); remover fica
                                // nele, longe do toque sem querer.
                                menuActions = listOfNotNull(
                                    if (!isCurrent) {
                                        BoomMenuAction(stringResource(R.string.feature_nowplaying_play_now), kind = BoomMenuKind.PlayNow) {
                                            viewModel.playQueueItem(playerIndexOf(entry))
                                        }
                                    } else {
                                        null
                                    },
                                    if (removable) {
                                        BoomMenuAction(stringResource(R.string.feature_nowplaying_remove), kind = BoomMenuKind.RemoveFromPlaylist) {
                                            viewModel.removeQueueItem(playerIndexOf(entry))
                                        }
                                    } else {
                                        null
                                    },
                                    // Música de outra pessoa não é da biblioteca daqui: nada de playlist, favorito, tags nem apagar.
                                    if (!isOthers) {
                                        BoomMenuAction(stringResource(R.string.feature_nowplaying_add_to_playlist), kind = BoomMenuKind.AddToPlaylist, page = { BoomAddToPlaylistPage(listOf(entry.item.uri)) })
                                    } else {
                                        null
                                    },
                                    if (!isOthers) favoriteAction(entry.item.uri) else null,
                                    entry.item.artist?.let { name ->
                                        BoomMenuAction(stringResource(R.string.feature_nowplaying_go_to_artist), kind = BoomMenuKind.GoToArtist) { onOpenArtist(name) }
                                    },
                                    if (!isOthers) {
                                        BoomMenuAction(stringResource(R.string.feature_nowplaying_edit_tags), kind = BoomMenuKind.EditTags) { onEditTags(entry.item.uri) }
                                    } else {
                                        null
                                    },
                                    if (!isOthers) {
                                        BoomMenuAction(stringResource(R.string.feature_nowplaying_delete_song), kind = BoomMenuKind.Delete, page = { DeleteSongPage(entry.item.title) { onDelete(entry.item.uri, entry.item.title) } })
                                    } else {
                                        null
                                    },
                                ),
                            )
                          }
                        }
                    }
                }
                item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
            }
            // Arrastar pela direita pula pela fila, mostrando a letra.
            BoomFastScroller(
                state = listState,
                // Sem balão de letra: a fila tem a ordem de tocar (e dá para mudar), não a alfabética.
                label = { null },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
            )
            }
        }
    }
    }
    // O aviso de desfazer sobe junto com a fila, logo acima da borda de baixo.
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 12.dp)
            .graphicsLayer { translationY = (1f - queueState.progress).coerceAtLeast(0f) * heightPx },
        contentAlignment = Alignment.BottomCenter,
    ) { BoomUndoSnackbarHost(undoHost) }
}

@Composable
private fun QueueRow(
    entry: QueueEntry,
    isCurrent: Boolean,
    inRoom: Boolean,
    people: List<com.boomlistener.core.player.RoomPerson>,
    viewModel: NowPlayingViewModel,
    onClick: () -> Unit,
    dragHandle: @Composable () -> Unit,
    menuActions: List<BoomMenuAction>,
) {
    val menuOpen = remember { mutableStateOf(false) }
    // TEMPORÁRIO (sai antes de qualquer release): a linha é recriada no meio do arraste?
    androidx.compose.runtime.DisposableEffect(entry.key) {
        com.boomlistener.core.common.DiagnosticLog.log("fila", "linha entrou: ${entry.item.title}")
        onDispose { com.boomlistener.core.common.DiagnosticLog.log("fila", "linha saiu: ${entry.item.title}") }
    }
    // Dedo no puxador = arrastar; aí segurar não abre o menu.
    val handlePressed = remember { mutableStateOf(false) }
    val sizePx = with(LocalDensity.current) { BoomListArtworkSize.roundToPx() }
    val artwork = rememberArtwork(viewModel, entry.item.uri, sizePx)
    val unknownArtist = stringResource(R.string.feature_nowplaying_unknown_artist)
    // Música de quem já saiu da sala: continua na fila (dá para tirar), mas esmaecida.
    val ownerLeft = inRoom && entry.item.uri.startsWith("party:") && entry.item.owner == null

    ListItem(
        // Segurar abre o mesmo menu dos três pontinhos.
        modifier = Modifier
            .alpha(if (ownerLeft) 0.5f else 1f)
            .clickableWithMenu(menuOpen, longPressEnabled = { !handlePressed.value }, onClick = onClick),
        colors = ListItemDefaults.colors(
            containerColor = if (isCurrent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
            headlineColor = if (isCurrent) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            supportingColor = if (isCurrent) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.trackPress(handlePressed)) { dragHandle() }
                Box {
                    BoomArtwork(image = artwork, fallbackText = entry.item.title)
                    // Na sala, de quem é a música: a bolinha no cantinho da capa.
                    val owner = entry.item.owner
                    if (inRoom && owner != null) {
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = 4.dp, y = 4.dp)
                                .background(if (isCurrent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                                .padding(2.dp),
                        ) {
                            // A foto de perfil da pessoa (a inicial só quando ela não mandou foto).
                            val person = people.firstOrNull { it.name == owner }
                            if (person != null) PersonAvatar(person, 18.dp) else BoomAvatar(owner, size = 18.dp)
                        }
                    }
                }
            }
        },
        trailingContent = {
            BoomMoreMenu(
                actions = menuActions,
                header = BoomMenuHeader(entry.item.title, entry.item.artist ?: unknownArtist, artwork),
                openState = menuOpen,
            )
        },
        headlineContent = { Text(entry.item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                text = (if (isCurrent) {
                    stringResource(R.string.feature_nowplaying_playing) + " • " + (entry.item.artist ?: unknownArtist)
                } else {
                    entry.item.artist ?: unknownArtist
                }) + (
                    // Só avisa quando o dono saiu; o nome de quem tem a música aparece na bolinha da capa, não como se fosse do artista.
                    if (ownerLeft) " • " + stringResource(R.string.feature_nowplaying_owner_left) else ""
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/** Quanto o fundo escurece com a fila aberta (o mesmo dos painéis do M3). */
private const val ScrimAlpha = 0.32f

/** Depois de soltar uma música, por quanto tempo a tela ignora filas com outra ordem. */
private const val PENDING_ORDER_HOLD_MS = 1_000L

private fun sameOrder(queue: List<QueueEntry>, keys: List<String>): Boolean =
    queue.size == keys.size && queue.indices.all { queue[it].key == keys[it] }
