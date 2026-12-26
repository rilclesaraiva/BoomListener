// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import com.boomlistener.core.player.PlaybackController
import com.boomlistener.core.player.PlaybackState
import com.boomlistener.data.library.LibraryRepository
import androidx.lifecycle.viewModelScope
import com.boomlistener.core.model.Lyrics
import com.boomlistener.data.lyrics.LyricsQuery
import com.boomlistener.data.lyrics.LyricsRepository
import com.boomlistener.data.lyrics.LyricsResult
import com.boomlistener.data.lyrics.lyricsFromText
import com.boomlistener.core.common.ExternalLinks
import com.boomlistener.core.player.NowPlayingItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import com.boomlistener.core.player.RoomPlayerState
import com.boomlistener.core.player.RoomPlaybackHooks
import kotlinx.coroutines.launch

/** Estado da letra da música atual. */
internal sealed interface LyricsUiState {
    data object Idle : LyricsUiState
    data object Loading : LyricsUiState
    data class Ready(val uri: String, val lyrics: Lyrics) : LyricsUiState
    data object NotFound : LyricsUiState
    data object Failed : LyricsUiState
}

/** Liga as telas do player ao controle de reprodução. */
internal class NowPlayingViewModel(
    private val controller: PlaybackController,
    private val library: LibraryRepository,
    private val lyricsRepository: LyricsRepository,
    /** Letra guardada dentro do arquivo (tag), que tem prioridade sobre a internet. */
    private val embeddedLyrics: suspend (uri: String) -> String? = { null },
    /** Ajustes → Reprodução → Letras: a da internet antes da que está no arquivo? */
    private val onlineLyricsFirst: () -> Boolean = { false },
) : ViewModel() {

    val state: StateFlow<PlaybackState> = controller.state

    /** A sala de ouvir junto, quando há uma (a fila muda de cara: dono de cada música, o que cada um pode fazer). */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val room: StateFlow<RoomPlayerState> = RoomPlaybackHooks.source
        .flatMapLatest { it?.state ?: flowOf(RoomPlayerState()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RoomPlayerState())

    /** Sobe quando tags foram editadas (capa e letra são lidas de novo). */
    val libraryVersion: StateFlow<Int> = combine(library.version, com.boomlistener.core.common.RoomArtwork.version) { a, b -> a + b }
        .stateIn(viewModelScope, SharingStarted.Eagerly, library.version.value)

    /** Só as tags editadas (sem as capas que chegam da sala): vale para as músicas desta biblioteca. */
    val tagsVersion: StateFlow<Int> get() = library.version

    /** Mostrando a letra no lugar da capa? */
    private val _showLyrics = MutableStateFlow(false)
    val showLyrics: StateFlow<Boolean> = _showLyrics.asStateFlow()

    // O banner de compartilhar com a letra também precisa dela (a pessoa pediu).
    private val shareWantsLyrics = MutableStateFlow(false)

    private val _lyrics = MutableStateFlow<LyricsUiState>(LyricsUiState.Idle)
    // Cada "tentar de novo" muda este número e dispara uma nova busca.
    private val retries = MutableStateFlow(0)
    // Versão da biblioteca da última letra carregada (letra editada = buscar de novo).
    private var lyricsVersion = -1
    val lyrics: StateFlow<LyricsUiState> = _lyrics.asStateFlow()

    init {
        // A letra só é buscada com a letra aberta ou o banner com letra
        // escolhido (privacidade: nada sai do aparelho sem o usuário pedir) e
        // de novo a cada troca de música.
        viewModelScope.launch {
            combine(
                _showLyrics,
                shareWantsLyrics,
                controller.state.map { it.item }.distinctUntilChanged(),
                retries,
                library.version,
            ) { show, share, item, _, version -> Triple(show || share, item, version) }.collectLatest { (show, item, version) ->
                if (!show || item == null) return@collectLatest
                val current = _lyrics.value
                if (current is LyricsUiState.Ready && current.uri == item.uri && version == lyricsVersion) {
                    return@collectLatest
                }
                lyricsVersion = version
                _lyrics.value = LyricsUiState.Loading

                // A letra guardada no próprio arquivo (não precisa de internet).
                suspend fun fromFile() = runCatching { lyricsFromText(embeddedLyrics(item.uri)) }.getOrNull()
                val onlineFirst = onlineLyricsFirst()
                if (!onlineFirst) {
                    fromFile()?.let {
                        _lyrics.value = LyricsUiState.Ready(item.uri, it)
                        return@collectLatest
                    }
                }

                // LRCLIB. Dá um instante para a duração da música chegar do player.
                if (controller.state.value.durationMs <= 0) delay(400)
                val query = LyricsQuery(
                    title = item.title,
                    artist = item.artist,
                    album = item.album,
                    durationMs = controller.state.value.durationMs,
                )
                val result = lyricsRepository.getLyrics(query)
                // Internet primeiro e ela não achou (ou falhou): a do arquivo serve.
                val fallback = if (onlineFirst && result !is LyricsResult.Found) fromFile() else null
                _lyrics.value = when {
                    result is LyricsResult.Found -> LyricsUiState.Ready(item.uri, result.lyrics)
                    fallback != null -> LyricsUiState.Ready(item.uri, fallback)
                    result == LyricsResult.NotFound -> LyricsUiState.NotFound
                    else -> LyricsUiState.Failed
                }
            }
        }
    }

    /** Link para compartilhar a música atual: no YouTube Music, ou a busca por ela. */
    suspend fun shareUrl(item: NowPlayingItem): String =
        ExternalLinks.youtubeMusicSearch(item.title, item.artist)

    /** O banner de compartilhar quer (ou não quer mais) a letra da música. */
    fun setShareLyrics(wanted: Boolean) {
        shareWantsLyrics.value = wanted
    }

    fun toggleLyrics() {
        _showLyrics.value = !_showLyrics.value
    }

    /** Tentar de novo depois de uma falha (ex.: estava sem internet). */
    fun retryLyrics() {
        _lyrics.value = LyricsUiState.Idle
        retries.value += 1
    }

    fun togglePlayPause() = controller.togglePlayPause()
    fun playQueueItem(index: Int) = controller.playQueueItem(index)
    fun skipToQueueItem(index: Int) = controller.skipToQueueItem(index)
    fun moveQueueItem(from: Int, to: Int) = controller.moveQueueItem(from, to)
    fun removeQueueItem(index: Int) = controller.removeQueueItem(index)
    fun undoQueueChange() = controller.undoQueueChange()

    /** "Explorar bibliotecas": põe no fim da fila da sala uma música de alguém (ou minha), pelo endereço da fila. */
    fun addToRoom(uri: String) {
        RoomPlaybackHooks.source.value?.addOwn(uri)
    }

    /** "Explorar bibliotecas": pede as capas das músicas que aparecem na lista (elas só chegam quando pedidas). */
    fun requestRoomCovers(uris: List<String>) {
        RoomPlaybackHooks.source.value?.requestCovers(uris)
    }

    /** Desfaz [addToRoom]: tira da fila a última música com esse endereço (se ainda estiver nela). */
    fun undoAddToRoom(uri: String) {
        val room = RoomPlaybackHooks.source.value ?: return
        val at = room.state.value.items.indexOfLast { it.item.uri == uri }
        if (at >= 1) room.removeQueued(at - 1)
    }
    fun next() = controller.next()
    fun previous() = controller.previous()
    fun toggleShuffle() = controller.toggleShuffle()
    fun cycleRepeatMode() = controller.cycleRepeatMode()
    fun seekTo(positionMs: Long) = controller.seekTo(positionMs)
    fun stop() = controller.stop()

    /** Mix: a música atual continua e o resto da biblioteca, misturado, vem depois. */
    fun mix() {
        viewModelScope.launch {
            val all = runCatching { library.getTracks() }.getOrDefault(emptyList())
            controller.replaceUpNext(buildMix(state.value.item?.uri, all))
        }
    }

    /** Recebe a posição de 0 a 1 vinda da barra de progresso. */
    fun seekToFraction(fraction: Float) {
        val duration = state.value.durationMs
        if (duration > 0) controller.seekTo((duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    suspend fun artwork(uri: String, sizePx: Int): Bitmap? = library.loadArtwork(uri, sizePx)
}
