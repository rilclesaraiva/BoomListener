// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.artist

import com.boomlistener.core.common.normalizedForSearch
import com.boomlistener.core.model.PopularTrack
import com.boomlistener.core.model.Release
import com.boomlistener.core.model.Track
import com.boomlistener.data.deezer.comparableTitle
import com.boomlistener.data.deezer.primaryArtistName
import com.boomlistener.data.deezer.splitArtistNames

/**
 * Músicas da biblioteca que são deste artista: o nome da tag é o dele (inclui "feat." dele mesmo) ou ele é
 * um dos artistas de uma tag com vários ("Patricia Janečková, Orchester Viva Music" conta para os dois).
 * Pedido do mantenedor em 29/11/2026, para a página do artista e a do álbum baterem; o nome inteiro com
 * vírgula ("Earth, Wind & Fire") continua achando as suas músicas.
 */
internal fun tracksOfArtist(allTracks: List<Track>, artistName: String): List<Track> {
    val wanted = primaryArtistName(artistName).normalizedForSearch()
    return allTracks.filter { track ->
        val tag = track.artist ?: return@filter false
        primaryArtistName(tag).normalizedForSearch() == wanted ||
            splitArtistNames(tag).any { it.normalizedForSearch() == wanted }
    }
}

/** Músicas que podem ser do álbum aberto: as do artista (como na página dele) ou cujo álbum tem este nome. */
internal fun albumCandidates(allTracks: List<Track>, artistName: String, albumTitle: String): List<Track> {
    val ofArtist = tracksOfArtist(allTracks, artistName).toSet()
    val album = comparableTitle(albumTitle)
    return allTracks.filter { track ->
        track in ofArtist || (album.isNotEmpty() && track.album?.let(::comparableTitle) == album)
    }
}

/** Quantos álbuns diferentes do artista existem na biblioteca. */
internal fun localAlbumCount(tracks: List<Track>): Int =
    tracks.mapNotNull { it.album?.let(::comparableTitle) }.filter { it.isNotEmpty() }.distinct().size

/**
 * Lançamentos que você já tem: o nome do álbum de alguma música sua bate com
 * o do lançamento (ignorando "(Deluxe)", "- Single", acentos…). Um single
 * também conta se você tem a música de mesmo nome.
 */
internal fun ownedReleaseIds(releases: List<Release>, localTracks: List<Track>): Set<Long> {
    val albums = localTracks.mapNotNull { it.album?.let(::comparableTitle) }.toSet()
    val titles = localTracks.map { comparableTitle(it.title) }.toSet()
    return releases.filter { release ->
        val title = comparableTitle(release.title)
        title in albums || (release.type == com.boomlistener.core.model.ReleaseType.Single && title in titles)
    }.map { it.id }.toSet()
}

/** Músicas populares que você já tem (mesmo título, ignorando versões e acentos). */
internal fun ownedPopularIds(top: List<PopularTrack>, localTracks: List<Track>): Set<Long> {
    val titles = localTracks.map { comparableTitle(it.title) }.toSet()
    return top.filter { comparableTitle(it.title) in titles }.map { it.id }.toSet()
}

/** Posição, na lista local do artista, da versão que você tem desta música popular (ou -1). */
internal fun localIndexOfPopular(track: PopularTrack, localTracks: List<Track>): Int {
    val title = comparableTitle(track.title)
    return localTracks.indexOfFirst { comparableTitle(it.title) == title }
}

/**
 * Para cada música do álbum, a sua versão local (mesmo título, ignorando
 * versões e acentos), ou null se você não tem. Mesma ordem do álbum.
 */
internal fun matchAlbumTracks(
    albumTracks: List<com.boomlistener.core.model.PopularTrack>,
    localTracks: List<Track>,
): List<Track?> {
    val byTitle = localTracks.groupBy { comparableTitle(it.title) }
    return albumTracks.map { byTitle[comparableTitle(it.title)]?.firstOrNull() }
}
