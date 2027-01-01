// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import com.boomlistener.core.designsystem.component.BoomAddToPlaylistPage
import com.boomlistener.data.library.FavoritesData
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.boomlistener.core.designsystem.component.BoomArtworkButtons
import com.boomlistener.core.designsystem.component.BoomButtonGroupSpacing
import com.boomlistener.core.designsystem.component.BoomGroupButtonStyle
import com.boomlistener.core.designsystem.component.BoomGroupButton
import com.boomlistener.core.designsystem.component.BoomButtonGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.designsystem.component.BoomArtwork
import com.boomlistener.core.designsystem.component.BoomIcons
import com.boomlistener.core.designsystem.component.BoomPlayPauseIcon
import com.boomlistener.core.designsystem.component.heartbeat
import com.boomlistener.core.designsystem.component.BoomPlaceholder
import com.boomlistener.core.common.ExternalLinks
import com.boomlistener.core.common.openUrl
import com.boomlistener.core.common.shareLink
import com.boomlistener.core.designsystem.component.BoomMenuAction
import com.boomlistener.core.designsystem.component.BoomMenuHeader
import com.boomlistener.core.designsystem.component.BoomMenuKind
import com.boomlistener.core.designsystem.component.BoomMoreMenu
import com.boomlistener.core.designsystem.component.artworkTintedBackground
import com.boomlistener.core.designsystem.theme.boomEffectsSpec
import com.boomlistener.core.designsystem.theme.boomSpatialSpec
import com.boomlistener.core.player.PlaybackSettingsData
import com.boomlistener.core.player.PlaybackState
import com.boomlistener.core.player.RepeatMode
import kotlinx.coroutines.CancellationException

private val ArtworkSizeForLoading = 720.dp

/**
 * O conteúdo do player em tela cheia (o painel que desliza fica em
 * [PlayerSheet]). Embaixo fica a faixa "A seguir": tocar ou puxar para cima
 * abre a fila ([QueuePanel]) por cima do player.
 */
@Composable
internal fun NowPlayingContent(
    onCollapse: () -> Unit,
    viewModel: NowPlayingViewModel,
    queueState: PlayerSheetState,
    onOpenArtist: (artistName: String) -> Unit,
    onEditTags: (trackUri: String) -> Unit,
    modifier: Modifier = Modifier,
    partyActive: Boolean = false,
    onOpenParty: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val item = state.item
    // Música com vários artistas: escolhe qual abrir num painel.
    val openArtist = rememberArtistOpener(onOpenArtist)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sizePx = with(LocalDensity.current) { ArtworkSizeForLoading.roundToPx() }
    val artwork = rememberArtwork(viewModel, item?.uri, sizePx)
    // A cor sai da capa pequena, a mesma do mini player: os dois ficam com o
    // mesmo tom e combinam quando um vira o outro.
    val artworkColor = rememberPlayerTint(viewModel, item?.uri)
    val showLyrics by viewModel.showLyrics.collectAsStateWithLifecycle()
    val lyrics by viewModel.lyrics.collectAsStateWithLifecycle()
    // A posição da letra sobrevive a ir para a capa e voltar; música nova, do topo.
    val lyricsScroll = remember(item?.uri) { LyricsScroll() }
    val spatial = boomSpatialSpec<Float>()
    val effects = boomEffectsSpec<Float>()
    val deleteSong = rememberSongDeleter()
    val playbackSettings = remember { PlaybackSettingsData.get(context.applicationContext) }
    val sleepTimer by playbackSettings.sleepTimer.collectAsStateWithLifecycle()
    val playbackPrefs by playbackSettings.prefs.collectAsStateWithLifecycle()
    var showShareCard by remember { mutableStateOf(false) }
    if (showShareCard && item != null) ShareCardSheet(viewModel, item, onDismiss = { showShareCard = false })

    // Com a letra aberta, o "voltar" fecha só a letra (a capa volta com a
    // mesma animação), não o player inteiro. A fila, quando aberta, tem prioridade.
    PredictiveBackHandler(enabled = showLyrics && !queueState.isVisible) { backEvents ->
        try {
            backEvents.collect { }
            viewModel.toggleLyrics()
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
    }

    Box(modifier.fillMaxSize()) {
        // Fundo tingido com a cor da capa da música atual.
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
          Box(Modifier.fillMaxSize().artworkTintedBackground(artworkColor)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp),
            ) {
                // Topo: minimizar + posição na fila.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                ) {
                    IconButton(onClick = onCollapse) {
                        Icon(BoomIcons.Collapse, stringResource(R.string.feature_nowplaying_collapse))
                    }
                    // O "x de y" agora fica na fila; o topo só tem os botões.
                    Spacer(Modifier.weight(1f))
                    // Sala de ouvir junto aberta: o ícone avisa e leva até ela.
                    if (partyActive) {
                        // Votação para pular em andamento: quantos votos há e quantos faltam.
                        item?.skipVotes?.let { votes ->
                            Text(
                                stringResource(R.string.feature_nowplaying_skip_votes, votes),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        val roomNow by viewModel.room.collectAsStateWithLifecycle()
                        if (roomNow.people.isNotEmpty()) {
                            // As bolinhas de quem está na sala; tocar leva até ela.
                            RoomAvatarStack(
                                people = roomNow.people,
                                ring = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClickLabel = stringResource(R.string.feature_nowplaying_party), onClick = onOpenParty)
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                            )
                        } else {
                            IconButton(onClick = onOpenParty) {
                                Icon(
                                    BoomIcons.Group,
                                    stringResource(R.string.feature_nowplaying_party),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    if (item != null) {
                        val othersSong = item.uri.startsWith("party:")
                        BoomMoreMenu(
                            actions = listOfNotNull(
                                // Letra: o mesmo que tocar na capa.
                                BoomMenuAction(
                                    stringResource(
                                        if (showLyrics) R.string.feature_nowplaying_hide_lyrics
                                        else R.string.feature_nowplaying_show_lyrics,
                                    ),
                                    kind = BoomMenuKind.Lyrics,
                                ) { viewModel.toggleLyrics() },
                                // Visualizador sobre a capa (o tipo fica em Ajustes → Aparência).
                                BoomMenuAction(
                                    stringResource(
                                        if (playbackPrefs.visualizer) R.string.feature_nowplaying_hide_visualizer
                                        else R.string.feature_nowplaying_show_visualizer,
                                    ),
                                    kind = BoomMenuKind.Visualizer,
                                ) { playbackSettings.setVisualizer(!playbackPrefs.visualizer) },
                                // Banner para stories/status: imagem ou vídeo com 30 s da música.
                                BoomMenuAction(stringResource(R.string.feature_nowplaying_share_card), kind = BoomMenuKind.ShareCard) {
                                    showShareCard = true
                                },
                                // Mix: enche a fila com o resto da biblioteca, misturado.
                                BoomMenuAction(stringResource(R.string.feature_nowplaying_mix), kind = BoomMenuKind.Mix) { viewModel.mix() },
                                BoomMenuAction(stringResource(R.string.feature_nowplaying_queue_open), kind = BoomMenuKind.Queue) { queueState.expand() },
                                BoomMenuAction(sleepTimerLabel(sleepTimer), kind = BoomMenuKind.SleepTimer, page = { SleepTimerPage(playbackSettings) }),
                                BoomMenuAction(
                                    stringResource(R.string.feature_nowplaying_speed) + " · " + formatSpeed(playbackPrefs.speed),
                                    kind = BoomMenuKind.Speed,
                                    page = { SpeedPage(playbackSettings) },
                                ),
                                // Música de outra pessoa da sala não é da biblioteca daqui: nada de playlist, tags, detalhes nem apagar.
                                if (!othersSong) BoomMenuAction(stringResource(R.string.feature_nowplaying_add_to_playlist), kind = BoomMenuKind.AddToPlaylist, page = { BoomAddToPlaylistPage(listOf(item.uri)) }) else null,
                                item.artist?.let { name ->
                                    BoomMenuAction(stringResource(R.string.feature_nowplaying_go_to_artist), kind = BoomMenuKind.GoToArtist) { openArtist(name) }
                                },
                                if (!othersSong) BoomMenuAction(stringResource(R.string.feature_nowplaying_edit_tags), kind = BoomMenuKind.EditTags) { onEditTags(item.uri) } else null,
                                if (!othersSong) BoomMenuAction(stringResource(R.string.feature_nowplaying_details), kind = BoomMenuKind.Details, page = { SongDetailsPage(item.uri, item.title) }) else null,
                                if (!othersSong) BoomMenuAction(stringResource(R.string.feature_nowplaying_delete_song), kind = BoomMenuKind.Delete, page = { DeleteSongPage(item.title) { deleteSong(item.uri, item.title) } }) else null,
                            ),
                            header = BoomMenuHeader(item.title, item.artist, artwork),
                            onShare = {
                                scope.launch {
                                    context.shareLink(
                                        url = viewModel.shareUrl(item),
                                        title = listOfNotNull(item.title, item.artist).joinToString(" — "),
                                    )
                                }
                            },
                            onYoutubeMusic = { context.openUrl(ExternalLinks.youtubeMusicSearch(item.title, item.artist)) },
                        )
                    }
                }

                if (item == null) {
                    BoomPlaceholder(
                        title = stringResource(R.string.feature_nowplaying_empty_title),
                        message = stringResource(R.string.feature_nowplaying_message),
                    )
                    return@Column
                }

                // Capa ⇄ letra: tocar na capa abre a letra, com a capa encolhendo
                // e esmaecendo enquanto a letra entra.
                val artworkArea: @Composable (Modifier) -> Unit = { areaModifier ->
                    AnimatedContent(
                        targetState = showLyrics,
                        transitionSpec = {
                            (fadeIn(effects) + scaleIn(spatial, initialScale = 0.92f)) togetherWith
                                (fadeOut(effects) + scaleOut(spatial, targetScale = 0.92f))
                        },
                        label = "artworkOrLyrics",
                        modifier = areaModifier,
                    ) { lyricsOn ->
                        if (lyricsOn) {
                            LyricsView(
                                state = lyrics,
                                positionMs = state.positionMs,
                                onSeek = viewModel::seekTo,
                                onRetry = viewModel::retryLyrics,
                                // Tocar na letra volta para a capa, como tocar na capa abriu a letra.
                                onTap = viewModel::toggleLyrics,
                                scroll = lyricsScroll,
                            )
                        } else {
                            // Deslizar a capa para os lados troca de música: a próxima
                            // (ou a anterior) já aparece ao lado enquanto o dedo puxa.
                            PrefetchNextArtwork(viewModel, state, sizePx)
                            QueuePager(
                                state = state,
                                onSkipTo = viewModel::skipToQueueItem,
                                pageSpacing = 24.dp,
                                modifier = Modifier.fillMaxSize(),
                            ) { song ->
                                // Cada página carrega a própria capa (usar a da música atual
                                // fazia a capa anterior piscar na página nova ao trocar).
                                val coverLoad = rememberArtworkLoad(viewModel, song.uri, sizePx)
                                val cover = coverLoad.image
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    // Quadrada no maior tamanho que cabe (em pé, a largura;
                                    // deitado, a altura).
                                    Box(Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true)) {
                                        BoomArtwork(
                                            image = cover,
                                            fallbackText = song.title,
                                            loading = coverLoad.loading,
                                            size = null,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                // Sem a cor por cima ao segurar: a capa é a arte, não um botão.
                                                .clickable(
                                                    interactionSource = null,
                                                    indication = null,
                                                    onClick = viewModel::toggleLyrics,
                                                ),
                                        )
                                        // Visualizador (menu ⋮ do player): só na capa da música que toca.
                                        if (playbackPrefs.visualizer && song.uri == item?.uri) {
                                            // Na cor da capa, como os botões e a barra de tempo.
                                            BoomArtworkButtons(seed = artworkColor, enabled = playbackPrefs.artworkButtons) {
                                                CoverVisualizer(
                                                    style = playbackPrefs.visualizerStyle,
                                                    playing = state.isPlaying,
                                                    cover = cover,
                                                    modifier = Modifier.matchParentSize().clip(MaterialTheme.shapes.extraLarge),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                val details: @Composable () -> Unit = {
                    Spacer(Modifier.height(16.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Tocar no nome do artista abre o perfil dele.
                    Text(
                        // Só o artista: o álbum repetia o nome da música nos singles.
                        text = item.artist ?: stringResource(R.string.feature_nowplaying_unknown_artist),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.then(
                            item.artist?.let { name -> Modifier.clickable { openArtist(name) } } ?: Modifier,
                        ),
                    )
                    }
                    // O coração cheio usa a cor de botão do tema: aqui, a cor da capa (opção de Aparência).
                    // Música de outra pessoa da sala não vai para os seus favoritos: sem coração.
                    if (!item.uri.startsWith("party:")) {
                        BoomArtworkButtons(seed = artworkColor, enabled = playbackPrefs.artworkButtons) {
                            FavoriteButton(item.uri)
                        }
                    }
                    }

                    Spacer(Modifier.height(24.dp))
                    // Arrastando a bolinha: o balão mostra onde ela está.
                    BoomArtworkButtons(seed = artworkColor, enabled = playbackPrefs.artworkButtons) {
                        SmoothSeekBar(
                            positionMs = state.positionMs,
                            durationMs = state.durationMs,
                            isPlaying = state.isPlaying,
                            speed = playbackPrefs.speed,
                            onSeek = viewModel::seekToFraction,
                            // O tempo do alvo fica no balão; o da esquerda segue a música.
                            dragLabel = { fraction -> formatTime((fraction * state.durationMs).toLong()) },
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime(state.positionMs), style = MaterialTheme.typography.labelMedium)
                        Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium)
                    }

                    Spacer(Modifier.height(16.dp))
                    // Opção de Aparência: botões na cor da capa.
                    BoomArtworkButtons(seed = artworkColor, enabled = playbackPrefs.artworkButtons) {
                        Controls(
                            isPlaying = state.isPlaying,
                            isBuffering = state.isBuffering,
                            shuffle = state.shuffle,
                            repeatMode = state.repeatMode,
                            onShuffle = viewModel::toggleShuffle,
                            onPrevious = viewModel::previous,
                            onPlayPause = viewModel::togglePlayPause,
                            onNext = viewModel::next,
                            onRepeat = viewModel::cycleRepeatMode,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    UpNextHandle(state = state, queueState = queueState)
                    // Folga para o puxador da fila não ficar colado no gesto de
                    // "ir para a tela inicial" do Android, que fica logo abaixo.
                    Spacer(Modifier.height(20.dp))
                }
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    artworkArea(Modifier.weight(1f).fillMaxWidth())
                    details()
                }
            }
          }
        }

        QueuePanel(
            queue = state.queue,
            queueIndex = state.queueIndex,
            queueSize = state.queueSize,
            queueState = queueState,
            viewModel = viewModel,
            onOpenArtist = openArtist,
            onEditTags = onEditTags,
            onDelete = deleteSong,
        )
    }
}

/**
 * Faixa de baixo do player: um "puxador" e duas pílulas, a saída de som (com
 * o nome do aparelho) e a próxima música. Tocar na de baixo ou puxar a faixa
 * para cima abre a fila, acompanhando o dedo.
 */
@Composable
private fun UpNextHandle(state: PlaybackState, queueState: PlayerSheetState) {
    val currentPosition = state.queue.indexOfFirst { it.index == state.queueIndex }
    val next = state.queue.getOrNull(currentPosition + 1)?.item

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .draggable(
                state = rememberDraggableState { delta -> queueState.dragBy(-delta) },
                orientation = Orientation.Vertical,
                onDragStopped = { velocity -> queueState.settle(-velocity) },
            )
            .padding(vertical = 8.dp),
    ) {
        DragHandle()
        Spacer(Modifier.height(12.dp))
        // Uma em cada ponta; nomes compridos encolhem com reticências.
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            DevicesPill(Modifier.weight(1f, fill = false).padding(end = 4.dp))
            PlayerPill(
                icon = BoomIcons.QueueMusic,
                text = if (next != null) {
                    stringResource(R.string.feature_nowplaying_up_next_song, next.title)
                } else {
                    stringResource(R.string.feature_nowplaying_queue_end)
                },
                onClick = queueState::expand,
                modifier = Modifier.weight(1f, fill = false).padding(start = 4.dp),
            )
        }
    }
}

/** Pílula pequena com ícone e texto, para as ações de baixo do player. */
@Composable
internal fun PlayerPill(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.height(40.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Barrinha horizontal que indica "dá para puxar". */
@Composable
internal fun DragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier
            .width(32.dp)
            .height(4.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
    )
}

@Composable
private fun Controls(
    isPlaying: Boolean,
    isBuffering: Boolean,
    shuffle: Boolean,
    repeatMode: RepeatMode,
    onShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onRepeat: () -> Unit,
) {
    // Grupo de botões de ponta a ponta (Material 3 Expressive): o play é o
    // maior e o único na cor primária, para ser o mais importante da tela.
    // Redondo pausado, mais quadrado tocando (a forma muda junto com o ícone).
    Column(Modifier.fillMaxWidth()) {
        BoomButtonGroup {
            BoomGroupButton(onClick = onPrevious, height = TransportHeight) {
                Icon(BoomIcons.SkipPrevious, stringResource(R.string.feature_nowplaying_previous), Modifier.size(32.dp))
            }
            BoomGroupButton(
                onClick = onPlayPause,
                height = TransportHeight,
                weight = 1.6f,
                style = BoomGroupButtonStyle.Filled,
                round = !isPlaying,
            ) {
                BoomPlayPauseIcon(
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    playDescription = stringResource(R.string.feature_nowplaying_play),
                    pauseDescription = stringResource(R.string.feature_nowplaying_pause),
                    loadingDescription = stringResource(R.string.feature_nowplaying_loading),
                    size = 40.dp,
                )
            }
            BoomGroupButton(onClick = onNext, height = TransportHeight) {
                Icon(BoomIcons.SkipNext, stringResource(R.string.feature_nowplaying_next), Modifier.size(32.dp))
            }
        }
        Spacer(Modifier.height(BoomButtonGroupSpacing))
        // Aleatório e repetir: pílulas com nome, cheias de cor quando ligadas.
        BoomButtonGroup {
            BoomGroupButton(
                onClick = onShuffle,
                height = ToggleHeight,
                style = BoomGroupButtonStyle.Toggle,
                checked = shuffle,
                round = true,
            ) {
                Icon(BoomIcons.Shuffle, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.feature_nowplaying_shuffle), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            BoomGroupButton(
                onClick = onRepeat,
                height = ToggleHeight,
                style = BoomGroupButtonStyle.Toggle,
                checked = repeatMode != RepeatMode.Off,
                round = true,
            ) {
                Icon(
                    if (repeatMode == RepeatMode.One) BoomIcons.RepeatOne else BoomIcons.Repeat,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.feature_nowplaying_repeat), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

private val TransportHeight = 80.dp
private val ToggleHeight = 48.dp

/** 215000 ms → "3:35". */
internal fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

/** Coração da música que está tocando: favoritar ou tirar dos favoritos. */
@Composable
private fun FavoriteButton(uri: String) {
    val context = LocalContext.current.applicationContext
    val repository = remember { FavoritesData.repository(context) }
    val favorites by repository.favorites.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val favorite = uri in favorites
    // "Tum tum": a cada vez que a música vira favorita, o coração pulsa e sobe duas vezes.
    var beat by remember { mutableIntStateOf(0) }
    IconButton(onClick = {
        if (!favorite) beat++
        scope.launch { repository.toggle(uri) }
    }) {
        Icon(
            modifier = Modifier.heartbeat(beat),
            imageVector = if (favorite) BoomIcons.Favorite else BoomIcons.FavoriteBorder,
            contentDescription = stringResource(if (favorite) R.string.feature_nowplaying_unfavorite else R.string.feature_nowplaying_favorite),
            tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
