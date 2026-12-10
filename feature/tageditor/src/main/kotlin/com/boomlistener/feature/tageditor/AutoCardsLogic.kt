// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

import com.boomlistener.core.model.Lyrics
import com.boomlistener.core.model.TrackTags
import com.boomlistener.data.lyrics.hasSyncedLyrics
import com.boomlistener.data.lyrics.matchesText
import com.boomlistener.data.lyrics.toLrcText

/*
 * Cartas automáticas: o que muda em cada música, decidido por funções puras (testadas).
 * "Só preencher o que falta" nunca troca um campo que o arquivo já tem; sem ele, o oficial
 * substitui (como o "Corrigir tags" do editor).
 */

/** Os campos que uma carta mostra como "antes → depois". */
internal enum class CardField { Title, Artist, Album, AlbumArtist, Year, Genre, Track, Disc }

internal data class FieldChange(val field: CardField, val before: String, val after: String)

/** As tags da música depois de aplicar as [official]: só o que falta ([fillOnly]) ou o oficial no lugar. */
internal fun mergedTags(current: TrackTags, official: TrackTags, fillOnly: Boolean): TrackTags {
    if (!fillOnly) return mergeSuggestion(current, official)
    fun fill(currentValue: String, officialValue: String) = currentValue.ifBlank { officialValue }
    return current.copy(
        title = fill(current.title, official.title),
        artist = fill(current.artist, official.artist),
        album = fill(current.album, official.album),
        albumArtist = fill(current.albumArtist, official.albumArtist),
        year = fill(current.year, official.year),
        // Exceção do "só preencher" (pedido do mantenedor, 10/12/2026): o gênero oficial achado é preferido ao do arquivo.
        genre = official.genre.ifBlank { current.genre },
        // O total anda junto com o número: só entra quando o número da faixa estava vazio.
        trackNumber = fill(current.trackNumber, official.trackNumber),
        trackTotal = if (current.trackNumber.isBlank()) official.trackTotal.ifBlank { current.trackTotal } else current.trackTotal,
        discNumber = fill(current.discNumber, official.discNumber),
        discTotal = if (current.discNumber.isBlank()) official.discTotal.ifBlank { current.discTotal } else current.discTotal,
    )
}

/** O que a carta mostra como mudança (a letra tem a sua marca própria). */
internal fun changesOf(before: TrackTags, after: TrackTags): List<FieldChange> = buildList {
    fun add(field: CardField, b: String, a: String) {
        if (b != a) add(FieldChange(field, b, a))
    }
    add(CardField.Title, before.title, after.title)
    add(CardField.Artist, before.artist, after.artist)
    add(CardField.Album, before.album, after.album)
    add(CardField.AlbumArtist, before.albumArtist, after.albumArtist)
    add(CardField.Year, before.year, after.year)
    add(CardField.Genre, before.genre, after.genre)
    add(CardField.Track, numberOf(before.trackNumber, before.trackTotal), numberOf(after.trackNumber, after.trackTotal))
    add(CardField.Disc, numberOf(before.discNumber, before.discTotal), numberOf(after.discNumber, after.discTotal))
}

/** Todos os campos da carta com o valor de [tags] (vazio quando não há), na ordem em que aparecem. */
internal fun fieldValues(tags: TrackTags): List<Pair<CardField, String>> = listOf(
    CardField.Title to tags.title,
    CardField.Artist to tags.artist,
    CardField.Album to tags.album,
    CardField.AlbumArtist to tags.albumArtist,
    CardField.Year to tags.year,
    CardField.Genre to tags.genre,
    CardField.Track to numberOf(tags.trackNumber, tags.trackTotal),
    CardField.Disc to numberOf(tags.discNumber, tags.discTotal),
)

private fun numberOf(number: String, total: String): String = when {
    number.isBlank() -> ""
    total.isBlank() -> number
    else -> "$number/$total"
}

/**
 * A capa nova a gravar, ou null para manter a do arquivo. Sem capa no arquivo, entra a encontrada. Com capa,
 * só troca se a encontrada for **maior** (lado maior pelo menos [COVER_GAIN] vezes o da atual): a mesma capa
 * reencodada ou do mesmo tamanho não vira carta. Sem como medir uma das imagens, vale só "diferente".
 * [fillOnly] só vale para os campos de texto e a letra.
 */
@Suppress("UNUSED_PARAMETER")
internal fun coverToWrite(currentCover: ByteArray?, found: ByteArray?, fillOnly: Boolean): ByteArray? {
    if (found == null) return null
    if (currentCover == null) return found
    if (currentCover.contentEquals(found)) return null
    val have = imageSize(currentCover)
    val offered = imageSize(found)
    if (have == null || offered == null) return found
    return if (maxOf(offered.first, offered.second) >= maxOf(have.first, have.second) * COVER_GAIN) found else null
}

/** Quanto maior (no lado maior) a capa encontrada precisa ser para trocar a do arquivo. */
internal const val COVER_GAIN = 1.1f

/** Largura × altura de uma imagem PNG ou JPEG, lendo só o cabeçalho; null se não for um dos dois ou estiver truncada. */
internal fun imageSize(bytes: ByteArray): Pair<Int, Int>? {
    fun u8(i: Int) = bytes[i].toInt() and 0xFF
    fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
    fun u32(i: Int) = (u8(i) shl 24) or (u8(i + 1) shl 16) or (u8(i + 2) shl 8) or u8(i + 3)
    if (bytes.size >= 24 && u8(0) == 0x89 && u8(1) == 'P'.code && u8(2) == 'N'.code && u8(3) == 'G'.code) {
        val width = u32(16)
        val height = u32(20)
        return if (width > 0 && height > 0) width to height else null
    }
    if (bytes.size < 4 || u8(0) != 0xFF || u8(1) != 0xD8) return null
    var i = 2
    while (i + 9 < bytes.size) {
        if (u8(i) != 0xFF) { i++; continue }
        val marker = u8(i + 1)
        if (marker == 0xFF) { i++; continue } // enchimento
        if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
            val height = u16(i + 5)
            val width = u16(i + 7)
            return if (width > 0 && height > 0) width to height else null
        }
        if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { i += 2; continue } // sem tamanho
        i += 2 + u16(i + 2)
    }
    return null
}

/**
 * O texto LRC da letra a gravar, ou null para manter a do arquivo. Só entra letra com tempos.
 * [fillOnly]: só se o arquivo não tem letra; senão, a sincronizada substitui a de lá (se for diferente).
 */
internal fun lyricsToWrite(currentLyrics: String, found: Lyrics?, fillOnly: Boolean): String? {
    if (found == null || !found.synced) return null
    if (fillOnly && currentLyrics.isNotBlank()) return null
    if (found.matchesText(currentLyrics) && hasSyncedLyrics(currentLyrics)) return null
    return found.toLrcText()
}
