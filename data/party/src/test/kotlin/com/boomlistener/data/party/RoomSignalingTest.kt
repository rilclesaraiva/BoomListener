// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Broker MQTT falso, em memória: um por endereço, entrega o que recebe a quem assinou o tópico. */
private class FakeBroker(var answersConnect: Boolean = true) {
    val subscribers = mutableListOf<FakeSocket>()
}

private class FakeSocket(val broker: FakeBroker, val listener: PartySocketListener) : PartySocket {
    var topic: String? = null
    var closed = false
    var sawDisconnect = false
    private val parser = MqttParser()

    fun deliver(bytes: ByteArray) = listener.onMessage(bytes)

    override fun send(bytes: ByteArray): Boolean {
        if (closed) return false
        for (packet in feed(bytes)) when (packet.first) {
            1 -> if (broker.answersConnect) deliver(byteArrayOf(0x20, 0x02, 0x00, 0x00))
            8 -> { topic = packet.second; broker.subscribers += this; deliver(byteArrayOf(0x90.toByte(), 0x03, 0x00, 0x01, 0x00)) }
            3 -> broker.subscribers.filter { it.topic == packet.second && !it.closed }.forEach { it.deliver(bytes) }
            14 -> sawDisconnect = true
        }
        return true
    }

    override fun close() { closed = true; broker.subscribers.remove(this) }

    /** Lê só o tipo do pacote e (para assinar ou publicar) o tópico, sem depender do MqttParser sob teste. */
    private fun feed(bytes: ByteArray): List<Pair<Int, String?>> {
        val type = (bytes[0].toInt() and 0xFF) shr 4
        var i = 1
        while (bytes[i].toInt() and 0x80 != 0) i++
        i++
        return when (type) {
            8 -> { i += 2; val n = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF); listOf(8 to String(bytes, i + 2, n)) }
            3 -> { val n = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF); listOf(3 to String(bytes, i + 2, n)) }
            else -> listOf(type to null)
        }
    }
}

private class FakeNetwork(val urls: List<String>) {
    val brokers = urls.associateWith { FakeBroker() }
    val sockets = mutableListOf<FakeSocket>()
    val factory = PartySocketFactory { url, listener ->
        val socket = FakeSocket(brokers.getValue(url), listener)
        sockets += socket
        // O WebSocket abre logo depois de criado, como o de verdade.
        socket.also { listener.onOpen() }
    }
}

class RoomSignalingTest {
    private val urls = listOf("wss://a", "wss://b", "wss://c")
    private val code = "K7M2QX"
    private val fastKey = deriveRoomKey(code, iterations = 1_000)

    private fun signaling(net: FakeNetwork, role: String, inbox: MutableList<SignalMessage>, status: MutableList<Pair<Int, Int>> = mutableListOf(), roomCode: String = code) =
        RoomSignaling(
            code = roomCode, role = role, brokers = net.urls, sockets = net.factory,
            key = if (roomCode == code) fastKey else deriveRoomKey(roomCode, iterations = 1_000),
            onMessage = { inbox += it }, onStatus = { ready, total -> status += ready to total },
        )

    @Test
    fun ficaProntoQuandoOsTresBrokersAssinam() {
        val net = FakeNetwork(urls)
        val status = mutableListOf<Pair<Int, Int>>()
        val host = signaling(net, "host", mutableListOf(), status)
        host.start()
        assertEquals(3, host.readyCount)
        assertEquals(3 to 3, status.last())
        assertEquals(0 to 3, status.first())
    }

    @Test
    fun convidadoEntraEAnfitriaoRecebeUmaVezSo() {
        val net = FakeNetwork(urls)
        val atHost = mutableListOf<SignalMessage>()
        val atGuest = mutableListOf<SignalMessage>()
        val host = signaling(net, "host", atHost); host.start()
        val guest = signaling(net, "guest", atGuest); guest.start()

        guest.send("join", "g1")

        // A mesma mensagem passou pelos 3 brokers e chegou 1 vez; o convidado não vê o próprio eco.
        assertEquals(1, atHost.size)
        assertEquals("join", atHost[0].type)
        assertEquals("g1", atHost[0].guest)
        assertEquals("guest", atHost[0].from)
        assertTrue(atGuest.isEmpty())
    }

    @Test
    fun ofertaERespostaIdaEVoltaComSdpComAcentos() {
        val net = FakeNetwork(urls)
        val atHost = mutableListOf<SignalMessage>()
        val atGuest = mutableListOf<SignalMessage>()
        val host = signaling(net, "host", atHost); host.start()
        val guest = signaling(net, "guest", atGuest); guest.start()

        host.send("offer", "g1", "v=0\r\na=candidate Björk")
        guest.send("answer", "g1", "v=0\r\na=answer")

        assertEquals("v=0\r\na=candidate Björk", atGuest.single().sdp)
        assertEquals("v=0\r\na=answer", atHost.single().sdp)
    }

    @Test
    fun brokerQueNaoResponde_naoImpedeOsOutros() {
        val net = FakeNetwork(urls)
        net.brokers.getValue("wss://b").answersConnect = false
        val atHost = mutableListOf<SignalMessage>()
        val host = signaling(net, "host", atHost); host.start()
        val guest = signaling(net, "guest", mutableListOf()); guest.start()
        assertEquals(2, host.readyCount)

        guest.send("join", "g1")
        assertEquals(1, atHost.size)
    }

    @Test
    fun outraSalaNaoLeNemRecebe() {
        val net = FakeNetwork(urls)
        val atHost = mutableListOf<SignalMessage>()
        val host = signaling(net, "host", atHost); host.start()
        val stranger = signaling(net, "guest", mutableListOf(), roomCode = "AAAAAA"); stranger.start()
        stranger.send("join", "x")
        assertTrue(atHost.isEmpty()) // tópico diferente: nem chega
    }

    @Test
    fun mensagemDeOutraChaveNoMesmoTopicoEIgnorada() {
        val net = FakeNetwork(urls)
        val atHost = mutableListOf<SignalMessage>()
        val host = signaling(net, "host", atHost); host.start()
        // Alguém publica lixo cifrado com outra chave no tópico certo
        val wrongKey = deriveRoomKey("BBBBBB", iterations = 1_000)
        val junk = mqttPublish(roomTopic(code), sealMessage(wrongKey, SignalMessage("guest", "z", "join", "g").toJson()).toByteArray())
        net.sockets.first().broker.subscribers.forEach { it.deliver(junk) }
        assertTrue(atHost.isEmpty())
    }

    @Test
    fun pararAvisaOsBrokersEFechaOsSockets() {
        val net = FakeNetwork(urls)
        val atHost = mutableListOf<SignalMessage>()
        val host = signaling(net, "host", atHost); host.start()
        val guest = signaling(net, "guest", mutableListOf()); guest.start()
        host.stop()
        assertTrue(net.sockets.take(3).all { it.closed && it.sawDisconnect })
        guest.send("join", "g1")
        assertTrue(atHost.isEmpty())
    }

    @Test
    fun comoModoOfflineAFabricaFalhaEOAppNaoQuebra() {
        val host = RoomSignaling(
            code = code, role = "host", brokers = urls,
            sockets = { _, _ -> throw java.io.IOException("Offline mode is on") },
            key = fastKey, onMessage = {},
        )
        host.start()
        assertEquals(0, host.readyCount)
        host.send("offer", "g1", "x") // sem broker pronto: não faz nada
        host.stop()
    }

    @Test
    fun brokerQueMandaLixoEDerrubado() {
        val net = FakeNetwork(urls)
        val host = signaling(net, "host", mutableListOf()); host.start()
        net.sockets[0].deliver(byteArrayOf(0x30, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x01))
        assertTrue(net.sockets[0].closed)
        assertEquals(2, host.readyCount)
    }

    @Test
    fun segundoStartNaoAbreSocketsDeNovo() {
        val net = FakeNetwork(urls)
        val host = signaling(net, "host", mutableListOf())
        host.start(); host.start()
        assertEquals(3, net.sockets.size)
        assertFalse(host.readyCount == 0)
    }
}
