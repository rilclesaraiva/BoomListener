// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomCryptoTest {
    // Gerado pelo laboratório (WebCrypto, Node) com o código K7M2QX e iv fixo de bytes 7:
    // o app precisa abrir o que a página manda.
    private val labTopic = "boomlistener/party/v1/77354c97f74a5d317fe62b4a16862916"
    private val labText = "BwcHBwcHBwcHBwcHhV0vfHZmAhxO9rZ9K_U5mG19PbkqAkoHOqMf9psEg24i5s8pwms2rRUT4IZYH4Gx1ckxeNsIfLJi9j2ZMqhTGpqFb2rVEazs5a3FKbw4Swz9"
    private val labPlain = """{"from":"host","i":"abc","t":"offer","g":"g1","sdp":"v=0 Björk"}"""

    @Test
    fun abreOQueOLaboratorioMandou() {
        assertEquals(labPlain, openMessage(deriveRoomKey("K7M2QX"), labText))
    }

    @Test
    fun mesmoTopicoQueOLaboratorio() {
        assertEquals(labTopic, roomTopic("K7M2QX"))
    }

    @Test
    fun idaEVoltaComAcentos() {
        val key = deriveRoomKey("K7M2QX", iterations = 1_000)
        val text = sealMessage(key, "Águas de Março – feat. Björk")
        assertEquals("Águas de Março – feat. Björk", openMessage(key, text))
    }

    @Test
    fun cadaEnvioUsaIvNovo() {
        val key = deriveRoomKey("K7M2QX", iterations = 1_000)
        assertNotEquals(sealMessage(key, "x"), sealMessage(key, "x"))
    }

    @Test
    fun outraSalaAdulteradoOuQuebradoViraNull() {
        val key = deriveRoomKey("K7M2QX", iterations = 1_000)
        val other = deriveRoomKey("AAAAAA", iterations = 1_000)
        val text = sealMessage(key, "segredo")
        assertNull(openMessage(other, text))
        assertNull(openMessage(key, text.dropLast(4) + "AAAA"))
        assertNull(openMessage(key, "curto"))
        assertNull(openMessage(key, ""))
        assertNull(openMessage(key, "não é base64!!"))
    }

    @Test
    fun topicosDeSalasDiferentesDiferem() {
        assertNotEquals(roomTopic("K7M2QX"), roomTopic("K7M2QY"))
        assertTrue(roomTopic("K7M2QX").startsWith("boomlistener/party/v1/"))
        assertFalse(roomTopic("K7M2QX").contains("K7M2QX"))
    }

    @Test
    fun mensagemDeSinalizacaoIdaEVolta() {
        val offer = SignalMessage("host", "id1", "offer", "g1", "v=0\r\na=x")
        assertEquals(offer, parseSignalMessage(offer.toJson()))
        val join = SignalMessage("guest", "id2", "join", "g1")
        assertEquals(join, parseSignalMessage(join.toJson()))
        assertNull(parseSignalMessage("lixo"))
        assertNull(parseSignalMessage("""{"t":"offer"}"""))
    }

    @Test
    fun filtroIgnoraEcoECopias() {
        val filter = SignalFilter(myRole = "host")
        val fromGuest = SignalMessage("guest", "a", "join", "g1")
        assertTrue(filter.accept(fromGuest))
        assertFalse(filter.accept(fromGuest)) // a mesma vinda de outro broker
        assertFalse(filter.accept(SignalMessage("host", "b", "offer", "g1", "x"))) // eco
        assertTrue(filter.accept(SignalMessage("guest", "c", "join", "g1")))
    }

    @Test
    fun filtroEsqueceOMaisAntigoSemCrescerSemLimite() {
        val filter = SignalFilter(myRole = "host", maxRemembered = 3)
        for (n in 1..4) filter.accept(SignalMessage("guest", "m$n", "join", "g"))
        assertTrue(filter.accept(SignalMessage("guest", "m1", "join", "g"))) // já tinha saído da memória
        assertFalse(filter.accept(SignalMessage("guest", "m4", "join", "g")))
    }
}
