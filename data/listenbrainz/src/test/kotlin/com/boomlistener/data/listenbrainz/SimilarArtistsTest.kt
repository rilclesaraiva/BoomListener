// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.listenbrainz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimilarArtistsTest {
    // Trecho de uma resposta real do ListenBrainz Labs (Portishead como referência).
    private val real = """[{"artist_mbid": "10adbe5e-a2c0-4bf3-8249-2b4cbf6e6ca8", "name": "Massive Attack", "comment": "", "type": "Group", "gender": null, "score": 8177, "reference_mbid": "8f6bd1e4-fbe1-4f50-aa9b-94c450ec0f11"}, {"artist_mbid": "87c5dedd-371d-4a53-9f7f-80522fb7f3cb", "name": "Bj\u00f6rk", "comment": "", "type": "Person", "gender": "Female", "score": 5196, "reference_mbid": "8f6bd1e4-fbe1-4f50-aa9b-94c450ec0f11"}, {"artist_mbid": "a74b1b7f-71a5-4011-9441-d0b5e4122711", "name": "Radiohead", "comment": "", "type": "Group", "gender": null, "score": 7354, "reference_mbid": "8f6bd1e4-fbe1-4f50-aa9b-94c450ec0f11"}]"""

    @Test
    fun leARespostaRealComAcentosEOrdenaPorNota() {
        val list = parseSimilarArtists(real)
        assertEquals(listOf("Massive Attack", "Radiohead", "Björk"), list.map { it.name })
        assertEquals(8177, list.first().score)
        assertEquals("10adbe5e-a2c0-4bf3-8249-2b4cbf6e6ca8", list.first().mbid)
    }

    @Test
    fun respeitaOLimite() {
        assertEquals(2, parseSimilarArtists(real, limit = 2).size)
    }

    @Test
    fun erroDoServidorOuListaVaziaViramListaVazia() {
        assertTrue(parseSimilarArtists("{\"error\": \"nothing found\"}").isEmpty())
        assertTrue(parseSimilarArtists("").isEmpty())
        assertTrue(parseSimilarArtists("[]").isEmpty())
    }

    @Test
    fun ignoraItemSemNomeOuSemMbid() {
        val json = """[{"artist_mbid": "", "name": "Sem ID", "score": 9}, {"artist_mbid": "abc", "name": " ", "score": 9}, {"artist_mbid": "def", "name": "Ok", "score": 1}]"""
        assertEquals(listOf("Ok"), parseSimilarArtists(json).map { it.name })
    }
}
