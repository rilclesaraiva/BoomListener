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
    fun soPreencherNaoTrocaOQueJaTemExcetoOGenero() {
        val current = TrackTags(title = "acai", artist = "Djavan", album = "", year = "", genre = "Brasil", trackNumber = "7")
        val merged = mergedTags(current, official, fillOnly = true)
        assertEquals("acai", merged.title)
        assertEquals("Luz", merged.album)
        assertEquals("1982", merged.year)
        assertEquals("MPB", merged.genre) // exceção: o gênero oficial é preferido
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

    private fun png(w: Int, h: Int, tag: Int = 0): ByteArray {
        val b = ByteArray(24)
        byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()).copyInto(b)
        for (k in 0..3) { b[16 + k] = (w shr (24 - 8 * k)).toByte(); b[20 + k] = (h shr (24 - 8 * k)).toByte() }
        b[23] = (h and 0xFF).toByte(); b[8] = tag.toByte() // o byte 8 só diferencia as imagens
        return b
    }

    private fun jpeg(w: Int, h: Int): ByteArray = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(),
        0xFF.toByte(), 0xE0.toByte(), 0, 4, 0, 0, // APP0 vazio (tamanho 4 = só o próprio campo + 2 bytes)
        0xFF.toByte(), 0xC0.toByte(), 0, 11, 8, (h shr 8).toByte(), h.toByte(), (w shr 8).toByte(), w.toByte(), 1, 0, 0,
    )

    @Test
    fun medeOTamanhoDePngEJpeg() {
        assertEquals(500 to 500, imageSize(png(500, 500)))
        assertEquals(600 to 640, imageSize(jpeg(600, 640)))
        assertNull(imageSize(byteArrayOf(1, 2, 3)))
        assertNull(imageSize(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
    }

    @Test
    fun capaSoTrocaQuandoFaltaOuAEncontradaEMaior() {
        val mine = png(500, 500, tag = 1)
        assertNull(coverToWrite(mine, null, fillOnly = false))
        assertNull(coverToWrite(mine, mine.copyOf(), fillOnly = false)) // igual: nada a trocar
        assertArrayEquals(mine, coverToWrite(null, mine, fillOnly = true)) // sem capa no arquivo: entra
        val same = png(500, 500, tag = 2)
        assertNull(coverToWrite(mine, same, fillOnly = false)) // mesmo tamanho: praticamente a mesma
        assertNull(coverToWrite(mine, jpeg(520, 520), fillOnly = false)) // só 4% maior: não compensa
        val bigger = jpeg(1000, 1000)
        assertArrayEquals(bigger, coverToWrite(mine, bigger, fillOnly = true)) // bem maior: troca
        assertNull(coverToWrite(bigger, mine, fillOnly = false)) // menor: mantém a do arquivo
        // sem como medir: vale "diferente"
        assertArrayEquals(byteArrayOf(2), coverToWrite(byteArrayOf(1), byteArrayOf(2), fillOnly = false))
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

    @Test
    fun soPreencherSemGeneroOficialMantemOGeneroDoArquivo() {
        val merged = mergedTags(TrackTags(genre = "Brasil"), TrackTags(genre = ""), fillOnly = true)
        assertEquals("Brasil", merged.genre)
    }

    @Test
    fun registroDescreveDiferencasSemNomes() {
        assertEquals("igual", diffKind("Pull", "Pull"))
        assertEquals("caixa", diffKind("PULL THE TRIGGER", "Pull The Trigger"))
        assertEquals("espaços", diffKind("A  B ", "A B"))
        assertEquals("acentos", diffKind("Açaí", "acai"))
        assertEquals("outro", diffKind("A", "B"))
        val a = TrackTags(title = "Um", artist = "X", trackNumber = "1", trackTotal = "1", genre = "Electro")
        val b = TrackTags(title = "UM", artist = "X", trackNumber = "1", trackTotal = "", genre = "Electro")
        assertEquals(listOf("título[caixa 2→2]", "total '1'→''"), diffTags(a, b))
        assertTrue(diffTags(a, a).isEmpty())
        assertTrue(!describeTags(a).contains("Um")) // sem nomes no registro
        assertEquals("sem", describeCover(null))
    }
}
