// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.discover

import com.boomlistener.core.common.normalizedForSearch
import com.boomlistener.core.model.ExternalArtist
import com.boomlistener.core.model.PopularTrack
import com.boomlistener.core.model.SearchTrack
import com.boomlistener.core.model.Track
import com.boomlistener.data.deezer.comparableTitle
import com.boomlistener.data.deezer.primaryArtistName
import com.boomlistener.data.deezer.splitArtistNames
import com.boomlistener.data.wellbeing.ArtistRank

/**
 * Recomendações do Descobrir: tudo calculado no aparelho, a partir do que você ouve e segue.
 * Só os nomes dos artistas-base vão ao Deezer (para pedir "artistas parecidos" e as populares).
 */

/** Um artista que você ouve ou segue, com o peso dele no seu gosto (0 a 1,5 mais ou menos). */
internal data class SeedArtist(val name: String, val weight: Double)

/** O gosto da pessoa: artistas-base, tudo o que ela já tem ou segue e as músicas do aparelho. */
internal data class Taste(
    val seeds: List<SeedArtist>,
    /** Nomes normalizados dos artistas que ela já tem no aparelho ou segue. */
    val known: Set<String>,
    val tracks: List<Track>,
)

internal data class ArtistSuggestion(val artist: ExternalArtist, val becauseOf: String)

internal const val MAX_SEEDS = 6

/**
 * Os artistas-base: os mais ouvidos de sempre (peso pela parte das audições) e os do último mês
 * (peso extra, para o gosto de agora pesar mais), mais os seguidos que ainda não entraram (peso pequeno).
 */
internal fun seedsOf(
    allTime: List<ArtistRank>,
    recent: List<ArtistRank>,
    followed: List<String>,
    limit: Int = MAX_SEEDS,
): List<SeedArtist> {
    val weights = LinkedHashMap<String, Pair<String, Double>>() // chave normalizada -> (nome, peso)
    fun add(name: String, weight: Double) {
        val key = primaryArtistName(name).normalizedForSearch()
        if (key.isEmpty()) return
        val current = weights[key]
        weights[key] = (current?.first ?: name) to ((current?.second ?: 0.0) + weight)
    }
    val topAll = allTime.maxOfOrNull { it.plays }?.takeIf { it > 0 }
    allTime.forEach { add(it.name, it.plays.toDouble() / (topAll ?: 1)) }
    val topRecent = recent.maxOfOrNull { it.plays }?.takeIf { it > 0 }
    recent.forEach { add(it.name, 0.5 * it.plays / (topRecent ?: 1)) }
    followed.forEach { add(it, 0.2) }
    return weights.values.sortedByDescending { it.second }.take(limit).map { SeedArtist(it.first, it.second) }
}

/** Nomes normalizados de todos os artistas das músicas do aparelho (cada um de uma tag com vários) e dos seguidos. */
internal fun knownArtists(tracks: List<Track>, followed: List<String>): Set<String> {
    val names = HashSet<String>()
    for (track in tracks) {
        val tag = track.artist ?: continue
        names += primaryArtistName(tag).normalizedForSearch()
        splitArtistNames(tag).forEach { names += it.normalizedForSearch() }
    }
    followed.forEach { names += primaryArtistName(it).normalizedForSearch() }
    names.remove("")
    return names
}

/**
 * Soma, para cada artista parecido, o peso dos artistas-base que o citam (mais alto na lista do Deezer
 * vale mais). Fora: quem você já tem ou segue, e os próprios artistas-base. O "porque" é o artista-base
 * que mais contribuiu.
 */
internal fun recommendArtists(
    related: List<Pair<SeedArtist, List<ExternalArtist>>>,
    known: Set<String>,
    limit: Int = 12,
): List<ArtistSuggestion> {
    val seedKeys = related.map { primaryArtistName(it.first.name).normalizedForSearch() }.toSet()
    class Acc(val artist: ExternalArtist) {
        var total = 0.0
        var bestSeed = ""
        var bestPart = 0.0
    }
    val found = LinkedHashMap<String, Acc>()
    for ((seed, list) in related) {
        list.forEachIndexed { position, artist ->
            val key = artist.name.normalizedForSearch()
            if (key.isEmpty() || key in known || key in seedKeys) return@forEachIndexed
            val part = seed.weight / (1 + position * 0.25)
            val acc = found.getOrPut(key) { Acc(artist) }
            acc.total += part
            if (part > acc.bestPart) {
                acc.bestPart = part
                acc.bestSeed = seed.name
            }
        }
    }
    return found.values
        .sortedByDescending { it.total }
        .take(limit)
        .map { ArtistSuggestion(it.artist, it.bestSeed) }
}

/**
 * Das populares do artista [seed], as que você ainda não tem no aparelho (pelo título comparável, que
 * ignora acento, maiúscula, "(Remastered)" e "- Single"), até [limit].
 */
internal fun missingPopular(seed: String, top: List<PopularTrack>, tracks: List<Track>, limit: Int = 3): List<SearchTrack> {
    val wanted = primaryArtistName(seed).normalizedForSearch()
    val owned = tracks
        .filter { track ->
            val tag = track.artist ?: return@filter false
            primaryArtistName(tag).normalizedForSearch() == wanted ||
                splitArtistNames(tag).any { it.normalizedForSearch() == wanted }
        }
        .map { comparableTitle(it.title) }
        .toSet()
    return top
        .filter { comparableTitle(it.title) !in owned }
        .take(limit)
        .map { SearchTrack(it.id, it.title, seed, it.albumTitle, it.coverUrl, it.link) }
}
