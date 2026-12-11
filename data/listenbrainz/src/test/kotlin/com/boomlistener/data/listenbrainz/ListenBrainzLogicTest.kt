// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.listenbrainz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenBrainzLogicTest {
    @Test
    fun semArtistaOuTituloNaoHaOQueEnviar() {
        assertNull(toListen(null, "Faixa 1", null, 1_000))
        assertNull(toListen("  ", "Faixa 1", null, 1_000))
        assertNull(toListen("<unknown>", "Faixa 1", null, 1_000))
        assertNull(toListen("Artista", " ", null, 1_000))
    }

    @Test
    fun acentosEFeatFicamComoEstaoNaTag() {
        val listen = toListen(" Beyoncé feat. Jay-Z ", "Crazy in Love", "<unknown>", 1_000)!!
        assertEquals("Beyoncé feat. Jay-Z", listen.artist)
        assertNull(listen.album)
    }

    @Test
    fun umaMusicaVaiComoSingleEEmSegundos() {
        val json = JSONObject(buildPayload(listOf(Listen("Sigur Rós", "Hoppípolla", "Takk...", 1_700_000_123_456)), "0.58.0"))
        assertEquals("single", json.getString("listen_type"))
        val item = json.getJSONArray("payload").getJSONObject(0)
        assertEquals(1_700_000_123L, item.getLong("listened_at"))
        val meta = item.getJSONObject("track_metadata")
        assertEquals("Sigur Rós", meta.getString("artist_name"))
        assertEquals("Hoppípolla", meta.getString("track_name"))
        assertEquals("Takk...", meta.getString("release_name"))
        assertEquals("BoomListener", meta.getJSONObject("additional_info").getString("media_player"))
    }

    @Test
    fun variasMusicasVaoComoImportESemAlbumNaoMandaCampo() {
        val json = JSONObject(buildPayload(listOf(Listen("A", "x", null, 1_000), Listen("B", "y", null, 2_000)), "1"))
        assertEquals("import", json.getString("listen_type"))
        assertEquals(2, json.getJSONArray("payload").length())
        assertTrue(!json.getJSONArray("payload").getJSONObject(0).getJSONObject("track_metadata").has("release_name"))
    }

    @Test
    fun aFilaCortaAsMaisAntigasNoLimite() {
        var queue = emptyList<Listen>()
        repeat(MAX_PENDING + 10) { queue = enqueue(queue, Listen("A", "t$it", null, it.toLong())) }
        assertEquals(MAX_PENDING, queue.size)
        assertEquals("t10", queue.first().title)
    }

    @Test
    fun aFilaVoltaIgualDoArquivo() {
        val queue = listOf(Listen("Mäkelä", "Ça va", "Álbum", 5_000), Listen("B", "y", null, 6_000))
        assertEquals(queue, readPending(writePending(queue)))
    }

    @Test
    fun arquivoEstragadoNaoDerrubaALeitura() {
        assertEquals(emptyList<Listen>(), readPending("[{\"a\":\"\",\"t\":\"x\"},5]"))
    }
}
