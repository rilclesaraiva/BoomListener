// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinkTest {
    @Test
    fun linkTemOCodigoDepoisDoJogoDaVelha() {
        assertEquals("https://rilclesaraiva.github.io/BoomListener/party/#K7M2QX", roomInviteLink("K7M-2QX"))
        assertEquals("https://rilclesaraiva.github.io/BoomListener/party/#K7M2QX", roomInviteLink("k7m2qx"))
        assertNull(roomInviteLink("abc"))
    }

    @Test
    fun leOLinkDaPaginaEDoApp() {
        assertEquals("K7M2QX", parseRoomInvite("https://rilclesaraiva.github.io/BoomListener/party/#K7M2QX"))
        assertEquals("K7M2QX", parseRoomInvite("https://rilclesaraiva.github.io/BoomListener/party#k7m-2qx"))
        assertEquals("K7M2QX", parseRoomInvite("boomlistener://party?code=K7M2QX"))
        assertEquals("K7M2QX", parseRoomInvite("  boomlistener://party/?code=k7m2qx  "))
    }

    @Test
    fun recusaOQueNaoEConvite() {
        assertNull(parseRoomInvite(null))
        assertNull(parseRoomInvite(""))
        assertNull(parseRoomInvite("https://rilclesaraiva.github.io/BoomListener/party/"))
        assertNull(parseRoomInvite("https://rilclesaraiva.github.io/BoomListener/party-lab/#K7M2QX"))
        assertNull(parseRoomInvite("https://example.com/BoomListener/party/#K7M2QX"))
        assertNull(parseRoomInvite("boomlistener://party?code=ABC"))
        assertNull(parseRoomInvite("boomlistener://other?code=K7M2QX"))
    }

    @Test
    fun voltaAoMesmoCodigo() {
        val code = "9ABCDE"
        assertEquals(code, parseRoomInvite(roomInviteLink(code)))
    }
}
