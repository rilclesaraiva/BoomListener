// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import com.boomlistener.core.player.PlaybackSettingsData
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.designsystem.component.BoomArtworkButtons
import com.boomlistener.core.designsystem.component.BoomArtwork
import com.boomlistener.core.designsystem.component.BoomIcons
import com.boomlistener.core.designsystem.component.BoomPlayPauseIcon
import com.boomlistener.core.designsystem.component.BoomArtworkSurface
import com.boomlistener.core.designsystem.component.LocalArtworkAccent
import com.boomlistener.core.designsystem.theme.boomEffectsSpec
import com.boomlistener.core.designsystem.theme.boomFastSpatialSpec
import com.boomlistener.core.designsystem.theme.boomSpatialSpec
import com.boomlistener.core.player.NowPlayingItem
import com.boomlistener.core.player.RoomPlayerState

/**
 * Mini player acima da barra de navegação. Só aparece quando há música na fila.
 *
 * Gestos: tocar ou puxar para cima abre o player em tela cheia; puxar para
 * baixo encerra a reprodução (a música para e o mini player some); deslizar
 * para os lados troca de música.
 */
@Composable
fun MiniPlayer(
    sheetState: PlayerSheetState,
    modifier: Modifier = Modifier,
) {
    val viewModel = nowPlayingViewModel()
    val liveState by viewModel.state.collectAsStateWithLifecycle()

    // Ao encerrar a música, a fila esvazia na hora, mas o mini player ainda
    // está saindo com animação. Sem isto ele piscaria vazio ("Artista
    // desconhecido", capa em branco, botão de tocar) nesse meio-tempo; com
    // isto ele sai mostrando a última música, como estava.
    var lastShownState by remember { mutableStateOf(liveState) }
    SideEffect { if (liveState.item != null) lastShownState = liveState }
    val state = if (liveState.item != null) liveState else lastShownState
    val item = state.item
    val visible = liveState.item != null
    val sizePx = with(LocalDensity.current) { 48.dp.roundToPx() }
    val artwork = rememberArtwork(viewModel, item?.uri, sizePx)
    // O mini player ganha o tom pastel da capa, para se destacar da barra de baixo.
    val artworkColor = rememberPlayerTint(viewModel, item?.uri)
    val context = LocalContext.current.applicationContext
    val playbackPrefs by remember { PlaybackSettingsData.get(context) }.prefs.collectAsStateWithLifecycle()

    val returnSpec = boomFastSpatialSpec<Float>()
    // Quanto o mini player foi puxado para baixo (px), no gesto de encerrar.
    // É estado simples, atualizado na hora a cada movimento do dedo.
    var dismissOffset by remember { mutableFloatStateOf(0f) }
    // Quanto o dedo desceu de fato (antes do "ímã"): é o que decide se o mini player se solta.
    var pullPx by remember { mutableFloatStateOf(0f) }
    val stickPx = with(LocalDensity.current) { MiniPlayerStick.toPx() }
    var heightPx by remember { mutableFloatStateOf(1f) }

    // Só volta o mini player para o lugar quando algo começar a tocar de novo
    // (antes disso ele ainda está saindo, e voltar agora causaria um salto).
    // Também quando a música é outra: o deslocamento de um "fechar" nunca pode
    // sobrar para a música seguinte (o mini player ficava abaixo da barra de
    // abas, apagado, com a música tocando).
    LaunchedEffect(visible, liveState.item?.uri) {
        if (visible) dismissOffset = 0f
    }

    val room by viewModel.room.collectAsStateWithLifecycle()
    Column(modifier) {
    AnimatedVisibility(
        visible = !visible && room.active,
        enter = expandVertically(boomSpatialSpec()) + fadeIn(boomEffectsSpec()),
        exit = shrinkVertically(boomSpatialSpec()) + fadeOut(boomEffectsSpec()),
    ) {
        RoomIdleMiniPlayer(room)
    }
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(boomSpatialSpec()) + fadeIn(boomEffectsSpec()),
        exit = shrinkVertically(boomSpatialSpec()) + fadeOut(boomEffectsSpec()),
    ) {
        val dragState = rememberDraggableState { delta ->
            val pullingDown = pullPx > 0f || (delta > 0f && sheetState.progress == 0f)
            if (pullingDown) {
                // Perto da posição de baixo ele "gruda" (cede só um pouco); passando do ímã, desgruda e segue o dedo.
                pullPx = (pullPx + delta).coerceAtLeast(0f)
                dismissOffset = magnetOffset(pullPx, stickPx)
            } else {
                sheetState.dragBy(-delta)
            }
        }
        BoomArtworkSurface(
            seed = artworkColor,
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
                .graphicsLayer {
                    translationY = dismissOffset
                    alpha = 1f - (dismissOffset / heightPx).coerceIn(0f, 1f) * 0.8f
                }
                .draggable(
                    state = dragState,
                    orientation = Orientation.Vertical,
                    onDragStopped = { velocity ->
                        val pulled = pullPx
                        pullPx = 0f
                        if (dismissOffset > 0f) {
                            // Solto ainda no ímã: volta ao lugar, mesmo com um deslize rápido sem querer.
                            val released = pulled > stickPx
                            val dismiss = released && (dismissOffset > heightPx * 0.4f || velocity > 1500f)
                            if (dismiss) {
                                // Primeiro encerra a música de verdade; depois
                                // termina de levar o mini player para baixo
                                // enquanto ele encolhe e some.
                                viewModel.stop()
                                animate(dismissOffset, heightPx, animationSpec = returnSpec) { value, _ ->
                                    dismissOffset = value
                                }
                                // Se mesmo assim ainda há música (o encerramento não
                                // valeu), o mini player volta ao lugar em vez de ficar escondido.
                                if (viewModel.state.value.item != null) {
                                    animate(dismissOffset, 0f, animationSpec = returnSpec) { value, _ ->
                                        dismissOffset = value
                                    }
                                }
                            } else {
                                animate(dismissOffset, 0f, animationSpec = returnSpec) { value, _ ->
                                    dismissOffset = value
                                }
                            }
                        } else {
                            sheetState.settle(-velocity)
                        }
                    },
                )
                .clickable(onClick = sheetState::expand),
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
                ) {
                    // Capa e nome deslizam para os lados (a próxima ou a anterior
                    // já aparece ao puxar); os botões ficam parados.
                    PrefetchNextArtwork(viewModel, state, sizePx)
                    QueuePager(
                        state = state,
                        onSkipTo = viewModel::skipToQueueItem,
                        pageSpacing = 16.dp,
                        modifier = Modifier.weight(1f),
                    ) { song ->
                        MiniPlayerSong(song, viewModel, sizePx)
                    }
                    IconButton(onClick = viewModel::previous) {
                        Icon(BoomIcons.SkipPrevious, stringResource(R.string.feature_nowplaying_previous))
                    }
                    // Opção de Aparência: o botão de tocar na cor da capa.
                    BoomArtworkButtons(seed = artworkColor, enabled = playbackPrefs.artworkButtons) {
                        FilledIconButton(onClick = viewModel::togglePlayPause) {
                            BoomPlayPauseIcon(
                                isPlaying = state.isPlaying,
                                isBuffering = state.isBuffering,
                                playDescription = stringResource(R.string.feature_nowplaying_play),
                                pauseDescription = stringResource(R.string.feature_nowplaying_pause),
                                loadingDescription = stringResource(R.string.feature_nowplaying_loading),
                            )
                        }
                    }
                    IconButton(onClick = viewModel::next) {
                        Icon(BoomIcons.SkipNext, stringResource(R.string.feature_nowplaying_next))
                    }
                }
                SmoothThinProgress(
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    isPlaying = state.isPlaying,
                    speed = playbackPrefs.speed,
                    // Tom da capa sobre o pastel (nunca preto puro).
                    color = LocalArtworkAccent.current,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
                )
            }
        }
    }
    }
}

/**
 * Sala aberta, mas nada tocando: sem música não há player cheio para abrir, então este cartão é a entrada para
 * "Explorar bibliotecas" (as bolinhas e o resto do cartão abrem o mesmo painel).
 */
@Composable
private fun RoomIdleMiniPlayer(room: RoomPlayerState) {
    val viewModel = nowPlayingViewModel()
    // Guarda a última sala mostrada: o cartão encolhe com a sala já vazia, sem piscar "0 pessoas".
    var shown by remember { mutableStateOf(room) }
    SideEffect { if (room.active) shown = room }
    var menu by remember { mutableStateOf(false) }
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
    // Mesmo cartão, mesmas margens e mesma altura do mini player normal (capa de 48 dp, linha fina embaixo).
    BoomArtworkSurface(
        seed = null,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clickable(onClickLabel = stringResource(R.string.feature_nowplaying_explore_title)) { menu = true },
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    Icon(BoomIcons.Group, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(
                        text = stringResource(R.string.feature_nowplaying_room_idle_title),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = pluralStringResource(R.plurals.feature_nowplaying_room_idle_people, shown.people.size, shown.people.size),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // O painel abre ancorado às bolinhas, no lado direito.
                Box {
                    RoomAvatarStack(shown.people, ring = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ExploreLibrariesMenu(
                        expanded = menu,
                        room = room,
                        onDismiss = { menu = false },
                        onPick = { menu = false; exploring = it },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

/** Capa e nome de uma música no mini player (uma página do carrossel). */
@Composable
private fun MiniPlayerSong(song: NowPlayingItem, viewModel: NowPlayingViewModel, sizePx: Int) {
    val artwork = rememberArtworkLoad(viewModel, song.uri, sizePx)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        BoomArtwork(image = artwork.image, fallbackText = song.title, size = 48.dp, loading = artwork.loading)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = song.artist ?: stringResource(R.string.feature_nowplaying_unknown_artist),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Quanto o dedo precisa descer, a partir da posição de baixo, para o mini player se soltar do "ímã". */
private val MiniPlayerStick = 48.dp
