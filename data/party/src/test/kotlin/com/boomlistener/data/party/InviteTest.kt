// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteTest {
    private val sdp = "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\na=candidate:1 1 udp 2122260223 192.168.0.2 5000 typ host\r\na=ice-ufrag:abcd\r\n" +
        "a=fmtp:111 minptime=10;useinbandfec=1\r\n".repeat(20)

    @Test
    fun idaEVolta() {
        assertEquals(sdp, unpackInvite(packInvite(sdp)))
    }

    @Test
    fun comprimeEComecaComZ() {
        val packed = packInvite(sdp)
        assertTrue(packed.startsWith("z"))
        assertTrue(packed.length < sdp.length)
        assertTrue(packed.all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }

    @Test
    fun leLinkInteiroEComEspacosEQuebras() {
        val packed = packInvite(sdp)
        assertEquals(sdp, unpackInvite("https://x.github.io/party/#o=$packed"))
        assertEquals(sdp, unpackInvite("  " + packed.chunked(40).joinToString("\n") + " "))
    }

    @Test
    fun semCompressaoComR() {
        val raw = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sdp":"v=0"}""".toByteArray())
        assertEquals("v=0", unpackInvite("r$raw"))
    }

    @Test
    fun lixoEIncompletoViramNull() {
        assertNull(unpackInvite(""))
        assertNull(unpackInvite("z"))
        assertNull(unpackInvite("zabc"))
        assertNull(unpackInvite("x" + packInvite(sdp).drop(1)))
        assertNull(unpackInvite(packInvite(sdp).dropLast(30)))
    }

    @Test
    fun recusaDescompressaoGigante() {
        val big = "a".repeat(2_000_000)
        assertNull(unpackInvite(packInvite(big), maxBytes = 64 * 1024))
    }

    @Test
    fun acentosSobrevivem() {
        val s = "a=msid-semantic: WMS Björk – Café ç"
        assertEquals(s, unpackInvite(packInvite(s)))
    }
}
