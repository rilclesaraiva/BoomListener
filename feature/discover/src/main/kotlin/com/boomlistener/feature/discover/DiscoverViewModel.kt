// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.discover

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boomlistener.core.common.ExternalLinks
import com.boomlistener.core.model.ExternalArtist
import com.boomlistener.core.model.SearchAlbum
import com.boomlistener.core.model.SearchTrack
import com.boomlistener.data.deezer.DeezerRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal data class DiscoverResults(
    val artists: List<ExternalArtist>,
    val albums: List<SearchAlbum>,
    val tracks: List<SearchTrack>,
)

internal sealed interface DiscoverState {
    /** Nada digitado (ou só uma letra). */
    data object Idle : DiscoverState
    data object Loading : DiscoverState
    /** Sem internet, modo offline ou o Deezer falhou em tudo. */
    data object Failed : DiscoverState
    data object NoResults : DiscoverState
    data class Found(val results: DiscoverResults) : DiscoverState
}

/** Menos que isto não vira busca (uma letra só devolve o mundo todo). */
internal const val MIN_QUERY = 2

/**
 * Busca do Descobrir: artistas, álbuns e músicas do Deezer, só como informação.
 * Nada daqui toca música de fora; as saídas são abrir a página no app, o YouTube Music, o Deezer ou compartilhar.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class DiscoverViewModel(
    private val deezer: DeezerRepository,
    private val debounceMs: Long = 400,
) : ViewModel() {
    val query = MutableStateFlow("")

    val state: StateFlow<DiscoverState> = query
        .map { it.trim() }
        .distinctUntilChanged()
        .flatMapLatest<String, DiscoverState> { text ->
            if (text.length < MIN_QUERY) {
                flowOf<DiscoverState>(DiscoverState.Idle)
            } else {
                flow<DiscoverState> {
                    emit(DiscoverState.Loading)
                    // Espera a pessoa parar de digitar (o flatMapLatest cancela a espera anterior).
                    delay(debounceMs)
                    emit(search(text))
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiscoverState.Idle)

    fun setQuery(text: String) {
        query.value = text
    }

    private suspend fun search(text: String): DiscoverState = coroutineScope {
        val artists = async { deezer.searchArtists(text) }
        val albums = async { deezer.searchAlbums(text) }
        val tracks = async { deezer.searchTracks(text) }
        val found = Triple(artists.await(), albums.await(), tracks.await())
        if (found.first == null && found.second == null && found.third == null) {
            DiscoverState.Failed
        } else {
            val results = DiscoverResults(found.first.orEmpty(), found.second.orEmpty(), found.third.orEmpty())
            if (results.artists.isEmpty() && results.albums.isEmpty() && results.tracks.isEmpty()) {
                DiscoverState.NoResults
            } else {
                DiscoverState.Found(results)
            }
        }
    }

    suspend fun remoteImage(url: String, sizePx: Int): Bitmap? = deezer.image(url, sizePx)

    /** Compartilhar manda o link de busca do YouTube Music (nunca a música). */
    fun shareUrl(title: String, artist: String?): String = ExternalLinks.youtubeMusicSearch(title, artist)
}
