// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.artist

import com.boomlistener.core.common.ExternalLinks
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.withTimeoutOrNull
import com.boomlistener.core.common.DiagnosticLog
import androidx.lifecycle.viewModelScope
import com.boomlistener.core.model.ArtistProfile
import com.boomlistener.core.model.Track
import com.boomlistener.core.player.PlaybackController
import com.boomlistener.data.deezer.DeezerRepository
import com.boomlistener.data.deezer.ProfileResult
import com.boomlistener.data.deezer.primaryArtistName
import com.boomlistener.data.wikipedia.ArtistBio
import com.boomlistener.data.wikipedia.BioResult
import com.boomlistener.data.wikipedia.WikipediaRepository
import com.boomlistener.data.library.LibraryRepository
import com.boomlistener.data.musicbrainz.MbArtistResult
import com.boomlistener.data.musicbrainz.MbWikidataResult
import com.boomlistener.data.musicbrainz.MusicBrainzRepository
import com.boomlistener.data.releases.FollowRepository
import com.boomlistener.data.releases.FollowedArtist
import com.boomlistener.data.releases.ReleaseAlertsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal sealed interface ProfileState {
    data object Loading : ProfileState
    /** [fromMusicBrainz]: o Deezer não achou; sem seguir, sem populares, álbuns abrem no site. */
    data class Ready(val profile: ArtistProfile, val fromMusicBrainz: Boolean = false) : ProfileState
    data object NotFound : ProfileState
    data object Failed : ProfileState
}

internal sealed interface BioState {
    data object Loading : BioState
    data class Ready(val bio: ArtistBio) : BioState
    data object NotFound : BioState
    data object Failed : BioState
}

internal data class ArtistUiState(
    val name: String,
    val localTracks: List<Track> = emptyList(),
    val localAlbums: Int = 0,
    val profile: ProfileState = ProfileState.Loading,
    val following: Boolean = false,
    /** Seguindo e com o sino ligado: lançamentos dele viram aviso. */
    val alertsOn: Boolean = false,
    val ownedReleases: Set<Long> = emptySet(),
    val ownedPopular: Set<Long> = emptySet(),
    val bio: BioState = BioState.Loading,
)

/** Tempo máximo da procura da biografia (MusicBrainz + Wikidata + Wikipédia). */
private const val BIO_TIMEOUT_MS = 60_000L

internal class ArtistViewModel(
    private val artistName: String,
    private val library: LibraryRepository,
    private val deezer: DeezerRepository,
    private val follows: FollowRepository,
    private val player: PlaybackController,
    private val wikipedia: WikipediaRepository,
    private val language: String,
    /** Reserva quando o Deezer não acha o artista. */
    private val musicBrainz: MusicBrainzRepository? = null,
    /** Sino de cada artista (avisos de lançamentos); null nos testes antigos. */
    private val alerts: ReleaseAlertsRepository? = null,
) : ViewModel() {

    private val localTracks = MutableStateFlow<List<Track>>(emptyList())
    private val profile = MutableStateFlow<ProfileState>(ProfileState.Loading)
    private val bio = MutableStateFlow<BioState>(BioState.Loading)

    val uiState: StateFlow<ArtistUiState> =
        combine(localTracks, profile, follows.followed, bio, alerts?.muted ?: flowOf(emptySet())) { tracks, profileState, followed, bioState, muted ->
            val ready = (profileState as? ProfileState.Ready)?.profile
            val following = ready != null && (profileState as? ProfileState.Ready)?.fromMusicBrainz != true &&
                followed.any { it.deezerId == ready.artist.id }
            ArtistUiState(
                name = ready?.artist?.name ?: artistName,
                localTracks = tracks,
                localAlbums = localAlbumCount(tracks),
                profile = profileState,
                following = following,
                alertsOn = following && ready != null && ready.artist.id !in muted,
                ownedReleases = ready?.let { ownedReleaseIds(it.releases, tracks) }.orEmpty(),
                ownedPopular = ready?.let { ownedPopularIds(it.topTracks, tracks) }.orEmpty(),
                bio = bioState,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ArtistUiState(name = artistName))

    init {
        viewModelScope.launch { localTracks.value = tracksOfArtist(library.getTracks(), artistName) }
        loadProfile()
        loadBio()
    }

    fun loadBio() {
        bio.value = BioState.Loading
        viewModelScope.launch { bio.value = fetchBio() }
    }

    /**
     * A biografia da Wikipédia. O artigo certo vem da Wikidata do artista (guardada pelo MusicBrainz),
     * nunca de uma busca pelo nome: sem a ligação, não há biografia (melhor nada que a de um homônimo).
     */
    private suspend fun fetchBio(): BioState {
        // TEMPORÁRIO (08/12/2026): registro "bio" (Diagnóstico); sai antes de qualquer release.
        val startedAt = System.currentTimeMillis()
        fun spent() = "${System.currentTimeMillis() - startedAt} ms"
        val lookup = musicBrainz ?: run {
            DiagnosticLog.log("bio", "sem MusicBrainz")
            return BioState.NotFound
        }
        // Nunca fica carregando para sempre: passou de um minuto, mostra o erro com "Tentar de novo".
        val state = withTimeoutOrNull(BIO_TIMEOUT_MS) {
            val albums = tracksOfArtist(library.getTracks(), artistName).mapNotNull { it.album }.distinct()
            DiagnosticLog.log("bio", "início: ${albums.size} álbuns locais, idioma=$language")
            val wikidataId = when (val link = lookup.artistWikidataId(artistName, albums)) {
                is MbWikidataResult.Found -> {
                    DiagnosticLog.log("bio", "MusicBrainz: ligação ${link.id} (${spent()})")
                    link.id
                }
                MbWikidataResult.NotFound -> {
                    DiagnosticLog.log("bio", "MusicBrainz: sem ligação com a Wikidata (${spent()})")
                    return@withTimeoutOrNull BioState.NotFound
                }
                MbWikidataResult.Failed -> {
                    DiagnosticLog.log("bio", "MusicBrainz: falhou (${spent()})")
                    return@withTimeoutOrNull BioState.Failed
                }
            }
            when (val result = wikipedia.artistBio(wikidataId, language)) {
                is BioResult.Found -> {
                    DiagnosticLog.log("bio", "Wikipédia: artigo em ${result.bio.language} (${spent()})")
                    BioState.Ready(result.bio)
                }
                BioResult.NotFound -> {
                    DiagnosticLog.log("bio", "Wikipédia: sem artigo (${spent()})")
                    BioState.NotFound
                }
                BioResult.Failed -> {
                    DiagnosticLog.log("bio", "Wikipédia: falhou (${spent()})")
                    BioState.Failed
                }
            }
        }
        if (state == null) DiagnosticLog.log("bio", "passou de ${BIO_TIMEOUT_MS / 1000} s sem resposta")
        return state ?: BioState.Failed
    }

    fun loadProfile() {
        profile.value = ProfileState.Loading
        viewModelScope.launch {
            profile.value = when (val result = deezer.artistProfile(artistName)) {
                is ProfileResult.Found -> ProfileState.Ready(result.profile)
                ProfileResult.NotFound -> fromMusicBrainz(deezerFailed = false)
                ProfileResult.Failed -> fromMusicBrainz(deezerFailed = true)
            }
        }
    }

    /**
     * O Deezer não achou (ou não respondeu): discografia do MusicBrainz, com
     * as capas do Cover Art Archive. Os álbuns do aparelho ajudam a escolher
     * entre artistas com o mesmo nome.
     */
    private suspend fun fromMusicBrainz(deezerFailed: Boolean): ProfileState {
        val fallback = musicBrainz ?: return if (deezerFailed) ProfileState.Failed else ProfileState.NotFound
        val albums = tracksOfArtist(library.getTracks(), artistName).mapNotNull { it.album }.distinct()
        return when (val result = fallback.artistProfile(artistName, albums)) {
            is MbArtistResult.Found -> ProfileState.Ready(result.profile, fromMusicBrainz = true)
            MbArtistResult.NotFound -> ProfileState.NotFound
            MbArtistResult.Failed -> if (deezerFailed) ProfileState.Failed else ProfileState.NotFound
        }
    }

    fun toggleFollow() {
        val current = profile.value as? ProfileState.Ready ?: return
        if (current.fromMusicBrainz) return // seguir usa o Deezer (radar de lançamentos)
        val ready = current.profile
        viewModelScope.launch {
            if (uiState.value.following) {
                follows.unfollow(ready.artist.id)
            } else {
                follows.follow(FollowedArtist(ready.artist.id, ready.artist.name))
            }
            // Seguir (ou deixar de seguir) volta o sino ao padrão: ligado.
            alerts?.setMuted(ready.artist.id, muted = false)
        }
    }

    /** Sino ao lado de "Seguindo": desliga ou religa os avisos só deste artista. */
    fun toggleAlerts() {
        val ready = (profile.value as? ProfileState.Ready)?.profile ?: return
        if (!uiState.value.following) return
        alerts?.setMuted(ready.artist.id, muted = uiState.value.alertsOn)
    }

    fun play(index: Int = 0) {
        val tracks = localTracks.value
        if (tracks.isNotEmpty()) player.play(tracks, index.coerceIn(tracks.indices))
    }

    fun shuffle() {
        val tracks = localTracks.value
        if (tracks.isNotEmpty()) player.playShuffled(tracks)
    }

    suspend fun remoteImage(url: String, sizePx: Int): Bitmap? = deezer.image(url, sizePx)

    suspend fun localArtwork(track: Track, sizePx: Int): Bitmap? = library.loadArtwork(track.uri, sizePx)

    /** Link para compartilhar uma música ou álbum: a busca por ele no YouTube Music. */
    fun shareUrl(title: String, artist: String?): String = ExternalLinks.youtubeMusicSearch(title, artist)
}
