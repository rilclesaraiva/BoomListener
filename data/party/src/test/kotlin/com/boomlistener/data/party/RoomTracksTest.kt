// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomTracksTest {
    private val catalog = listOf(
        CatalogEntry("host", "k1", "Água de Beber", "Ana", "Álbum 1", 200_000),
        CatalogEntry("g1", "k2", "Soldier (feat. Z)", "Bia", "Álbum 2", 180_000),
    )

    @Test
    fun tocandoVemPrimeiroEDepoisAFilaComDados() {
        val list = roomTracks(NowPlaying("host", "k1", true), listOf(QueueItem("g1", "k2")), catalog, selfId = "host")
        assertEquals(listOf("k1", "k2"), list.map { it.trackKey })
        assertEquals("Água de Beber", list[0].title)
        assertEquals(180_000, list[1].durationMs)
        assertTrue(list[0].own)
        assertFalse(list[1].own)
    }

    @Test
    fun filaComDonoQueSaiuFicaDeForaMasATocarSemDadosContinua() {
        val list = roomTracks(NowPlaying("g9", "kx", true), listOf(QueueItem("g9", "ky")), catalog, selfId = "host")
        assertEquals(1, list.size)
        assertEquals("", list[0].title)
    }

    @Test
    fun semNadaTocandoOuNaFilaEhVazio() {
        assertTrue(roomTracks(null, emptyList(), catalog, "host").isEmpty())
    }
}
