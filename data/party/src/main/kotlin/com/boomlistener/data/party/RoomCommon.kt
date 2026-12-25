// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import java.text.Normalizer

/** Uma música que mais de uma pessoa da sala tem; [pick] é a cópia que vai para a fila e [owners] quem a tem. */
data class CommonTrack(val pick: CatalogEntry, val owners: List<String>)

/**
 * "Em comum" (a versão da sala das recomendações do grupo da Jam): músicas que **duas ou mais pessoas** têm, achadas
 * por título + artista (sem acento, maiúscula, pontuação nem trecho entre parênteses, como "(feat. X)" ou
 * "[Remastered]"). Fica só no aparelho, com o catálogo que a sala já tem. A cópia sugerida é a de [selfId] quando ele
 * tem, senão a da primeira pessoa; a lista vem das mais compartilhadas para as menos.
 */
fun commonTracks(catalog: List<CatalogEntry>, selfId: String): List<CommonTrack> {
    val groups = LinkedHashMap<String, MutableList<CatalogEntry>>()
    for (entry in catalog) {
        val key = commonKey(entry.title, entry.artist) ?: continue
        groups.getOrPut(key) { mutableListOf() } += entry
    }
    return groups.values
        .map { copies -> copies.distinctBy { it.ownerId } }
        .filter { it.size >= 2 }
        .map { copies -> CommonTrack(copies.firstOrNull { it.ownerId == selfId } ?: copies.first(), copies.map { it.ownerId }) }
        .sortedByDescending { it.owners.size }
}

/** Chave de comparação de título + artista; nula quando falta o título (nada a comparar). */
internal fun commonKey(title: String, artist: String): String? {
    val t = simplify(title)
    if (t.isEmpty()) return null
    return t + "|" + simplify(artist)
}

private val bracketed = Regex("""[(\[{][^)\]}]*[)\]}]""")
private val accents = Regex("\\p{M}+")

private fun simplify(text: String): String =
    Normalizer.normalize(text.replace(bracketed, " "), Normalizer.Form.NFD)
        .replace(accents, "")
        .lowercase()
        .filter { it.isLetterOrDigit() }
