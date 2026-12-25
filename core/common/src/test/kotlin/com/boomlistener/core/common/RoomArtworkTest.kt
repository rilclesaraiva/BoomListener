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
        repeat(80) { RoomArtwork.put("party:a:$it", byteArrayOf(it.toByte())) }
        assertNull(RoomArtwork.get("party:a:0"))
        assertArrayEquals(byteArrayOf(79), RoomArtwork.get("party:a:79"))
    }
}
