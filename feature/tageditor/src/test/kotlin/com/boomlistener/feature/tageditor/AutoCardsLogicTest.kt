// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

import com.boomlistener.core.model.LyricLine
import com.boomlistener.core.model.Lyrics
import com.boomlistener.core.model.TrackTags
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val official = TrackTags(
    title = "Açaí", artist = "Djavan", album = "Luz", albumArtist = "Djavan", year = "1982",
    genre = "MPB", trackNumber = "3", trackTotal = "9", discNumber = "1", discTotal = "1",
)
private val synced = Lyrics(listOf(LyricLine(1000, "Primeira"), LyricLine(2000, "Segunda")), synced = true, source = "LRCLIB")

class AutoCardsLogicTest {
    @Test
    fun soPreencherNaoTrocaOQueJaTem() {
        val current = TrackTags(title = "acai", artist = "Djavan", album = "", year = "", genre = "Brasil", trackNumber = "7")
        val merged = mergedTags(current, official, fillOnly = true)
        assertEquals("acai", merged.title)
        assertEquals("Luz", merged.album)
        assertEquals("1982", merged.year)
        assertEquals("Brasil", merged.genre)
        assertEquals("7", merged.trackNumber)
        assertEquals("", merged.trackTotal) // o total só entra com o número vazio
    }

    @Test
    fun totalDaFaixaVemJuntoQuandoONumeroFalta() {
        val merged = mergedTags(TrackTags(title = "x"), official, fillOnly = true)
        assertEquals("3", merged.trackNumber)
        assertEquals("9", merged.trackTotal)
    }

    @Test
    fun semSoPreencherOOficialSubstitui() {
        val current = TrackTags(title = "acai", artist = "Djavan", genre = "Brasil")
        val merged = mergedTags(current, official, fillOnly = false)
        assertEquals("Açaí", merged.title)
        assertEquals("MPB", merged.genre)
    }

    @Test
    fun mudancasSoListamOQueMudou() {
        val before = TrackTags(title = "Açaí", artist = "Djavan", album = "", trackNumber = "3")
        val after = mergedTags(before, official, fillOnly = true)
        val changes = changesOf(before, after)
        assertEquals(
            listOf(CardField.Album, CardField.AlbumArtist, CardField.Year, CardField.Genre, CardField.Disc),
            changes.map { it.field },
        )
        assertEquals(FieldChange(CardField.Album, "", "Luz"), changes.first())
        // O total da faixa não mexe sozinho: número já existia.
        assertEquals("1/1", changes.last().after)
    }

    @Test
    fun nadaMudaNadaListado() {
        assertTrue(changesOf(official, mergedTags(official, official, fillOnly = false)).isEmpty())
    }

    @Test
    fun capaSoPreencheQuandoFaltaEmSoPreencher() {
        val mine = byteArrayOf(1)
        val found = byteArrayOf(2)
        assertArrayEquals(found, coverToWrite(mine, found, fillOnly = true)) // a oficial troca, como no editor
        assertArrayEquals(found, coverToWrite(null, found, fillOnly = true))
        assertArrayEquals(found, coverToWrite(mine, found, fillOnly = false))
        assertNull(coverToWrite(mine, byteArrayOf(1), fillOnly = false)) // igual: nada a trocar
        assertNull(coverToWrite(mine, null, fillOnly = false))
    }

    @Test
    fun letraSoComTemposEOSoPreencherRespeitaALetraDoArquivo() {
        val plain = Lyrics(listOf(LyricLine(0, "A")), synced = false, source = "LRCLIB")
        assertNull(lyricsToWrite("", plain, fillOnly = false)) // sem tempos não entra
        assertNull(lyricsToWrite("", null, fillOnly = false))
        assertTrue(lyricsToWrite("", synced, fillOnly = true)!!.contains("Primeira"))
        assertNull(lyricsToWrite("letra minha", synced, fillOnly = true))
        assertTrue(lyricsToWrite("letra minha", synced, fillOnly = false)!!.contains("Segunda"))
    }

    @Test
    fun fieldValuesListaTudoNaOrdemEJuntaNumeroETotal() {
        val tags = TrackTags(title = "A", artist = "B", trackNumber = "4", trackTotal = "9", discNumber = "1")
        val values = fieldValues(tags)
        assertEquals(CardField.entries.toList(), values.map { it.first })
        assertEquals("4/9", values.first { it.first == CardField.Track }.second)
        assertEquals("1", values.first { it.first == CardField.Disc }.second)
        assertEquals("", values.first { it.first == CardField.Genre }.second)
    }
}
