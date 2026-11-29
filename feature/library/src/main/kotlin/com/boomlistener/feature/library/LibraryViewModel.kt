// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.library

import com.boomlistener.core.common.runCatchingSuspend
import com.boomlistener.data.deezer.latestTrackOf
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boomlistener.core.model.Track
import com.boomlistener.core.player.PlaybackController
import com.boomlistener.data.library.LibraryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import com.boomlistener.core.common.ExternalLinks
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal class LibraryViewModel(
    private val repository: LibraryRepository,
    private val player: PlaybackController,
    /** Foto do artista no Deezer pelo nome (null nos testes ou sem achar). */
    private val artistPhoto: suspend (name: String, sizePx: Int) -> Bitmap? = { _, _ -> null },
    /** A capa do lançamento mais novo do artista no Deezer (a que a página dele usa sem foto). */
    private val artistLatestCover: suspend (name: String, sizePx: Int) -> Bitmap? = { _, _ -> null },
) : ViewModel() {

    // null = ainda não carregou.
    private val allTracks = MutableStateFlow<List<Track>?>(null)
    private val query = MutableStateFlow("")

    // Recentes, álbuns e artistas: só recalcula quando as músicas mudam (não a cada letra da busca).
    private val home = allTracks.map { tracks -> tracks?.let { buildHomeSections(it) } }

    val uiState: StateFlow<LibraryUiState> =
        combine(allTracks, query, repository.version, home) { tracks, currentQuery, version, sections ->
            if (tracks == null) {
                LibraryUiState.Loading
            } else {
                LibraryUiState.Success(
                    tracks = filterTracks(tracks, currentQuery),
                    totalCount = tracks.size,
                    query = currentQuery,
                    version = version,
                    // O topo fica também durante a busca: nada pula enquanto se digita.
                    home = sections?.takeIf { !it.isEmpty },
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState.Loading)

    init {
        // Tags editadas: relê a lista (títulos e capas novos).
        viewModelScope.launch {
            repository.version.drop(1).collect { if (allTracks.value != null) load() }
        }
    }

    /** Lê (ou relê) as músicas do aparelho. Chamado quando a permissão existe. */
    fun load() {
        viewModelScope.launch { allTracks.value = repository.getTracks() }
    }

    /** Relê só se a biblioteca já foi carregada (ao voltar para o app); a primeira leitura é do [load]. */
    fun refresh() {
        if (allTracks.value != null) load()
    }

    fun onQueryChange(newQuery: String) {
        query.value = newQuery
    }

    /**
     * Toca [track] usando como fila a lista que está na tela (se houver busca,
     * só os resultados dela).
     */
    fun play(track: Track) {
        val visible = (uiState.value as? LibraryUiState.Success)?.tracks ?: return
        val index = visible.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: return
        player.play(visible, index)
    }

    /** "Tocar": a lista da tela, do começo. */
    fun playAll() {
        val visible = (uiState.value as? LibraryUiState.Success)?.tracks ?: return
        if (visible.isNotEmpty()) player.play(visible, 0)
    }

    /** Toca as adicionadas recentemente, a partir da de posição [index]. */
    fun playRecent(index: Int) {
        val recent = (uiState.value as? LibraryUiState.Success)?.home?.recent ?: return
        if (index in recent.indices) player.play(recent, index)
    }

    /** "Tocar aleatório": embaralha a biblioteca inteira (a busca não conta). */
    /** Toca uma lista (ex.: um álbum pelo menu), do começo. */
    fun playTracks(tracks: List<Track>) {
        if (tracks.isNotEmpty()) player.play(tracks, 0)
    }

    fun shuffleTracks(tracks: List<Track>) {
        if (tracks.isNotEmpty()) player.playShuffled(tracks)
    }

    fun shuffleAll() {
        // Sempre a biblioteca inteira, mesmo com texto na busca (29/11/2026): quem quer embaralhar um artista
        // abre a página dele. Antes embaralhava só o resultado da busca, e uma busca esquecida prendia o aleatório.
        val all = allTracks.value ?: return
        if (all.isNotEmpty()) player.playShuffled(all)
    }

    /** Link para compartilhar: a música no YouTube Music, ou a busca por ela. */
    suspend fun shareUrl(track: Track): String =
        ExternalLinks.youtubeMusicSearch(track.title, track.artist)

    suspend fun artwork(track: Track, sizePx: Int): Bitmap? =
        repository.loadArtwork(track.uri, sizePx)

    /**
     * A imagem do artista: a foto do Deezer pelo nome; sem ela (sem internet, artista
     * que o Deezer não conhece) e com [coverFallback], o último lançamento dele (o do Deezer, senão o do aparelho).
     */
    suspend fun artistImage(name: String, sizePx: Int, coverFallback: Boolean): Bitmap? {
        if (name.isBlank()) return null
        runCatchingSuspend { artistPhoto.invoke(name, sizePx) }.getOrNull()?.let { return it }
        if (!coverFallback) return null
        runCatchingSuspend { artistLatestCover.invoke(name, sizePx) }.getOrNull()?.let { return it }
        val track = latestTrackOf(allTracks.value.orEmpty(), name) ?: return null
        return repository.loadArtwork(track.uri, sizePx)
    }
}
