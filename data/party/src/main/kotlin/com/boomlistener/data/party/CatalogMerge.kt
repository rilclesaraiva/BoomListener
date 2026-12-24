// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import com.boomlistener.core.common.normalizedForSearch
import kotlin.math.abs

/** Uma música da sala e quem pode tocá-la (mais de um dono quando todos têm a mesma). */
data class MergedTrack(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    /** Quem tem a música, na ordem em que foram vistos. */
    val owners: List<CatalogEntry>,
)

private val FEAT = Regex("""[(\[]?\s*\b(feat|ft|featuring)\.?\s[^)\]]*[)\]]?""", RegexOption.IGNORE_CASE)
private val NON_ALNUM = Regex("[^a-z0-9]+")

/** Título ou artista sem acento, sem "feat. …", sem pontuação, para comparar. */
internal fun partyKey(text: String): String =
    text.replace(FEAT, " ").normalizedForSearch().replace(NON_ALNUM, " ").trim()

private const val SAME_DURATION_MS = 3_000L

/**
 * Junta os catálogos de todos numa lista só. Duas entradas são a mesma música
 * quando título e artista batem (sem acento, "feat." ou pontuação) e a duração
 * difere até 3 s; assim a faixa continua tocável se um dos donos sair. A
 * ordem segue a primeira aparição.
 */
fun mergeCatalogs(entries: List<CatalogEntry>): List<MergedTrack> {
    val merged = mutableListOf<MergedTrack>()
    for (e in entries) {
        val title = partyKey(e.title)
        val artist = partyKey(e.artist)
        val index = merged.indexOfFirst {
            partyKey(it.title) == title && partyKey(it.artist) == artist && abs(it.durationMs - e.durationMs) <= SAME_DURATION_MS
        }
        if (index < 0) {
            merged += MergedTrack(e.title, e.artist, e.album, e.durationMs, listOf(e))
        } else if (merged[index].owners.none { it.ownerId == e.ownerId && it.trackKey == e.trackKey }) {
            merged[index] = merged[index].copy(owners = merged[index].owners + e)
        }
    }
    return merged
}

/**
 * A faixa ainda pode tocar? Só se algum dono continua na sala ([present] são os
 * ids de quem está). Sem dono presente, a tela mostra a faixa cinza.
 */
fun isAvailable(track: MergedTrack, present: Set<String>): Boolean = track.owners.any { it.ownerId in present }

/** Quem toca a faixa agora: o primeiro dono que continua na sala, ou `null`. */
fun pickOwner(track: MergedTrack, present: Set<String>): CatalogEntry? = track.owners.firstOrNull { it.ownerId in present }
