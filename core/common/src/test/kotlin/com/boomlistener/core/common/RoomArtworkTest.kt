// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.common

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomArtworkTest {
    @After fun tearDown() = RoomArtwork.clear()

    @Test
    fun guardaPeloEnderecoEAvisaQuandoMuda() {
        val before = RoomArtwork.version.value
        val uri = RoomArtwork.uri("ana", "content://x/1")
        assertEquals("party:ana:content://x/1", uri)
        assertNull(RoomArtwork.get(uri))
        RoomArtwork.put(uri, byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), RoomArtwork.get(uri))
        assertEquals(before + 1, RoomArtwork.version.value)
    }

    @Test
    fun guardaSoAsMaisRecentes() {
        repeat(450) { RoomArtwork.put("party:a:$it", byteArrayOf(it.toByte())) }
        assertNull(RoomArtwork.get("party:a:0"))
        assertArrayEquals(byteArrayOf(449.toByte()), RoomArtwork.get("party:a:449"))
    }

    @Test
    fun carimboMudaSoQuandoACapaDaFaixaChega() {
        val a = RoomArtwork.uri("ana", "a")
        val b = RoomArtwork.uri("ana", "b")
        assertEquals(0, RoomArtwork.stamp(a))
        RoomArtwork.put(a, byteArrayOf(1))
        val stampA = RoomArtwork.stamp(a)
        RoomArtwork.put(b, byteArrayOf(2)) // outra capa chega: a chave de "a" não muda
        assertEquals(stampA, RoomArtwork.stamp(a))
        assertEquals(true, RoomArtwork.stamp(b) > stampA)
    }
}
