// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.discover

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boomlistener.core.common.ExternalLinks
import com.boomlistener.core.common.normalizedForSearch
import com.boomlistener.core.model.ExternalArtist
import com.boomlistener.core.model.SearchAlbum
import com.boomlistener.core.model.SearchTrack
import com.boomlistener.data.deezer.DeezerRepository
import com.boomlistener.data.deezer.ProfileResult
import com.boomlistener.data.deezer.relatedWithoutSelf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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

internal sealed interface ForYouState {
    data object Loading : ForYouState
    /** Sem o que recomendar: ainda sem escuta, sem internet ou nada novo. */
    data object Empty : ForYouState
    data class Ready(val artists: List<ArtistSuggestion>, val songs: List<SearchTrack>) : ForYouState
}

/** Menos que isto não vira busca (uma letra só devolve o mundo todo). */
internal const val MIN_QUERY = 2

/** Do ListenBrainz entram só os primeiros (cada nome vira uma busca no Deezer). */
private const val FALLBACK_NAMES = 8

/**
 * Busca do Descobrir: artistas, álbuns e músicas do Deezer, só como informação.
 * Nada daqui toca música de fora; as saídas são abrir a página no app, o YouTube Music, o Deezer ou compartilhar.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class DiscoverViewModel(
    private val deezer: DeezerRepository,
    private val taste: suspend () -> Taste = { Taste(emptyList(), emptySet(), emptyList()) },
    /** Nomes de artistas parecidos com o dado (ListenBrainz), para quando o Deezer não tem nenhum. */
    private val similarNames: suspend (String) -> List<String> = { emptyList() },
    private val debounceMs: Long = 400,
) : ViewModel() {
    private val _forYou = MutableStateFlow<ForYouState>(ForYouState.Loading)

    /** "Para você": artistas parecidos com os que você ouve e populares que ainda não tem. */
    val forYou: StateFlow<ForYouState> = _forYou

    init {
        viewModelScope.launch { _forYou.value = loadForYou() }
    }

    private suspend fun loadForYou(): ForYouState {
        val mine = taste()
        if (mine.seeds.isEmpty()) return ForYouState.Empty
        val gate = Semaphore(3)
        // Um pedido por artista-base (com cache); os que falham ficam de fora.
        val lookups = coroutineScope {
            mine.seeds.map { seed ->
                async { seed to gate.withPermit { (deezer.artistProfile(seed.name) as? ProfileResult.Found)?.profile } }
            }.awaitAll()
        }
        // Reserva: artista-base sem "parecidos" no Deezer (ou que o Deezer nem achou) ganha os do ListenBrainz,
        // trazidos de volta ao Deezer pelo nome (o app abre as páginas de artista pelo Deezer).
        val related = coroutineScope {
            lookups.map { (seed, profile) ->
                async {
                    val fromDeezer = profile?.let { relatedWithoutSelf(it.related, it.artist) }.orEmpty()
                    seed to fromDeezer.ifEmpty { gate.withPermit { fallbackRelated(seed.name) } }
                }
            }.awaitAll()
        }
        val artists = recommendArtists(related, mine.known)
        val profiles = lookups.mapNotNull { (seed, profile) -> profile?.let { seed to it } }
        // As populares que faltam: só dos artistas-base de maior peso (os 3 primeiros), até 8 no total.
        val songs = profiles.take(3).flatMap { (seed, profile) -> missingPopular(seed.name, profile.topTracks, mine.tracks) }.take(8)
        return if (artists.isEmpty() && songs.isEmpty()) ForYouState.Empty else ForYouState.Ready(artists, songs)
    }

    private suspend fun fallbackRelated(seedName: String): List<ExternalArtist> {
        val names = runCatching { similarNames(seedName) }.getOrDefault(emptyList()).take(FALLBACK_NAMES)
        return names.mapNotNull { name ->
            val key = name.normalizedForSearch()
            deezer.searchArtists(name)?.firstOrNull { it.name.normalizedForSearch() == key }
        }
    }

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
