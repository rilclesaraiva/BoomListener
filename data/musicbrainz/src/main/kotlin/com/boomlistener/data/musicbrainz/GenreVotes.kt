// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.musicbrainz

/*
 * Gêneros pelos votos do MusicBrainz, no espírito do Picard (ideia reescrita, sem copiar código):
 * somam-se os votos da gravação e do grupo de lançamento (do artista, se nada aparecer),
 * ficam só os gêneros com pelo menos [MIN_GENRE_USAGE]% dos votos do primeiro, no máximo
 * [MAX_GENRES], com a primeira letra de cada palavra maiúscula, em ordem alfabética.
 */

internal const val MIN_GENRE_USAGE = 90
internal const val MAX_GENRES = 5

/** "math rock" → "Math Rock"; "j-pop" → "J-Pop"; "mpb" → "MPB". */
internal fun titleCaseGenre(name: String): String {
    val lower = name.trim().lowercase()
    if (lower in ACRONYMS) return lower.uppercase()
    if (lower == "r&b") return "R&B"
    return lower.split(' ').joinToString(" ") { word ->
        word.split('-').joinToString("-") { part -> part.replaceFirstChar { it.uppercase() } }
    }
}

private val ACRONYMS = setOf("mpb", "edm", "idm")

/** Soma os votos de várias fontes e devolve o texto do gênero ("Pop; Rock"), ou vazio sem votos. */
internal fun pickGenres(sources: List<Map<String, Int>>, minUsage: Int = MIN_GENRE_USAGE, max: Int = MAX_GENRES): String {
    val votes = mutableMapOf<String, Int>()
    for (source in sources) for ((name, count) in source) {
        val key = name.trim().lowercase()
        if (key.isNotEmpty()) votes[key] = (votes[key] ?: 0) + count.coerceAtLeast(1)
    }
    val top = votes.values.maxOrNull() ?: return ""
    return votes.entries
        .filter { 100 * it.value / top >= minUsage }
        .sortedByDescending { it.value }
        .take(max)
        .map { titleCaseGenre(it.key) }
        .sorted()
        .joinToString("; ")
}
