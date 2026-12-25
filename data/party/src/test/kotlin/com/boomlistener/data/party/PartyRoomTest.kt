// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class RoomPeer(val events: PartyPeerEvents, val tag: Int) : PartyPeer {
    var closed = false
    override suspend fun createOffer() = "offer-$tag"
    override suspend fun acceptOffer(offerSdp: String) = "answer-$tag"
    override suspend fun acceptAnswer(answerSdp: String) {}
    override fun send(data: ByteArray) = true
    override val bufferedBytes: Long = 0
    override fun close() { if (!closed) { closed = true; events.onDisconnected() } }
}

private class RoomPeers : PartyPeerFactory {
    val created = mutableListOf<RoomPeer>()
    override fun create(events: PartyPeerEvents): PartyPeer = RoomPeer(events, created.size + 1).also { created += it }
}

private class RoomChannel(val code: String, val role: String, val deliver: (SignalMessage) -> Unit) : SignalChannel {
    var closed = false
    val sent = mutableListOf<SignalMessage>()
    override fun send(type: String, guest: String, sdp: String?) { sent += SignalMessage(role, "i${sent.size}", type, guest, sdp) }
    override fun close() { closed = true }
    fun count(type: String, guest: String? = null) = sent.count { it.type == type && (guest == null || it.guest == guest) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PartyRoomTest {
    private class Rig(scope: TestScope, codes: List<String> = listOf("K7M2QX", "9ABCDE")) {
        val peers = RoomPeers()
        val channels = mutableListOf<RoomChannel>()
        private val queue = ArrayDeque(codes)
        val room = PartyRoom(scope, peers, { code, role, cb -> RoomChannel(code, role, cb).also { channels += it } }, newCode = { queue.removeFirst() })
        fun join(from: String, id: String, name: String, channel: RoomChannel = channels.last()) =
            channel.deliver(SignalMessage("guest", "m$from$id${channels.size}${System.nanoTime()}", "join", id, name))
    }

    @Test
    fun criarDaOCodigoNaFormaDeTelaEAbreOPontoDeEncontro() = runTest {
        val rig = Rig(this)
        assertEquals("K7M-2QX", rig.room.create())
        assertEquals(RoomState.Hosting("K7M-2QX"), rig.room.state.value)
        assertEquals("K7M2QX", rig.channels.single().code)
        assertEquals("host", rig.channels.single().role)
        rig.room.leave()
    }

    @Test
    fun comAutoAceitarOConvidadoApareceNaListaEFicaConectado() = runTest {
        val rig = Rig(this)
        rig.room.create()
        rig.join("a", "a", "Ana"); runCurrent()
        var h = rig.room.state.value as RoomState.Hosting
        assertEquals(listOf(RoomPerson("a", "Ana", connected = false)), h.people)
        rig.peers.created[0].events.onConnected()
        h = rig.room.state.value as RoomState.Hosting
        assertEquals(listOf(RoomPerson("a", "Ana", connected = true)), h.people)
        rig.room.leave()
    }

    @Test
    fun comAprovacaoOPedidoApareceEAceitarOMoveParaALista() = runTest {
        val rig = Rig(this)
        rig.room.create(autoAccept = false)
        rig.join("b", "b", "Beto"); runCurrent()
        var h = rig.room.state.value as RoomState.Hosting
        assertEquals(listOf(RoomRequest("b", "Beto")), h.requests)
        assertTrue(h.people.isEmpty())
        rig.room.approve("b"); runCurrent()
        h = rig.room.state.value as RoomState.Hosting
        assertTrue(h.requests.isEmpty())
        assertEquals("Beto", h.people.single().name)
        rig.room.leave()
    }

    @Test
    fun recusarTiraOPedidoEAvisaOConvidado() = runTest {
        val rig = Rig(this)
        rig.room.create(autoAccept = false)
        rig.join("b", "b", "Beto"); runCurrent()
        rig.room.deny("b"); runCurrent()
        assertTrue((rig.room.state.value as RoomState.Hosting).requests.isEmpty())
        assertEquals(1, rig.channels.last().count("deny", "b"))
        rig.room.leave()
    }

    @Test
    fun pedidoQueCaducaSomeDaLista() = runTest {
        val rig = Rig(this)
        rig.room.create(autoAccept = false)
        rig.join("b", "b", "Beto"); runCurrent()
        advanceTimeBy(GUEST_FIND_ROOM_MS + 1); runCurrent()
        assertTrue((rig.room.state.value as RoomState.Hosting).requests.isEmpty())
        rig.room.leave()
    }

    @Test
    fun ligarOAutoAceitarAceitaOsPendentesELimpaAFila() = runTest {
        val rig = Rig(this)
        rig.room.create(autoAccept = false)
        rig.join("b", "b", "Beto"); runCurrent()
        rig.room.setAutoAccept(true); runCurrent()
        val h = rig.room.state.value as RoomState.Hosting
        assertTrue(h.autoAccept); assertTrue(h.requests.isEmpty())
        assertEquals(listOf("b"), h.people.map { it.id })
        rig.room.leave()
    }

    @Test
    fun removerTiraAPessoaERecomendaCodigoNovo() = runTest {
        val rig = Rig(this)
        rig.room.create()
        rig.join("a", "a", "Ana"); rig.join("b", "b", "Beto"); runCurrent()
        rig.peers.created.forEach { it.events.onConnected() }
        rig.room.kick("a")
        val h = rig.room.state.value as RoomState.Hosting
        assertEquals(listOf("b"), h.people.map { it.id })
        assertTrue(h.suggestNewCode)
        advanceTimeBy(1_000); runCurrent() // o aviso "removido" sai antes de fechar a conexão
        assertTrue(rig.peers.created[0].closed)
        rig.room.leave()
    }

    @Test
    fun redefinirCodigoTrocaOPontoDeEncontroEMantemQuemEstava() = runTest {
        val rig = Rig(this)
        rig.room.create()
        rig.join("a", "a", "Ana"); runCurrent()
        rig.peers.created[0].events.onConnected()
        rig.room.kick("zz") // recomenda a troca
        assertEquals("9AB-CDE", rig.room.resetCode())
        val h = rig.room.state.value as RoomState.Hosting
        assertEquals("9AB-CDE", h.code)
        assertTrue(!h.suggestNewCode)
        assertEquals(listOf("a"), h.people.map { it.id })
        assertTrue(rig.channels[0].closed)
        assertEquals("9ABCDE", rig.channels[1].code)
        rig.room.leave()
    }

    @Test
    fun resetCodeSemSalaNaoFazNada() = runTest {
        val rig = Rig(this)
        assertNull(rig.room.resetCode())
        assertEquals(RoomState.Idle, rig.room.state.value)
    }

    @Test
    fun entrarComCodigoRuimFalhaSemAbrirNada() = runTest {
        val rig = Rig(this)
        rig.room.join("abc", "Ana")
        assertEquals(RoomState.Failed(RoomFailure.BadCode), rig.room.state.value)
        assertTrue(rig.channels.isEmpty())
    }

    @Test
    fun entrarAceitaCodigoComHifenEMinusculasEMandaONome() = runTest {
        val rig = Rig(this)
        rig.room.join("k7m-2qx", "Ana"); runCurrent()
        assertEquals(RoomState.Joining("K7M-2QX"), rig.room.state.value)
        assertEquals("K7M2QX", rig.channels.single().code)
        assertEquals("guest", rig.channels.single().role)
        assertEquals("Ana", rig.channels.single().sent.first { it.type == "join" }.sdp)
        rig.room.leave()
    }

    private fun TestScope.connectGuest(rig: Rig, channelIndex: Int, peerIndex: Int) {
        rig.channels[channelIndex].deliver(SignalMessage("host", "o$channelIndex", "offer", rig.room.guestSession!!.id, "offer-x")); runCurrent()
        rig.peers.created[peerIndex].events.onConnected()
    }

    @Test
    fun convidadoConectaFicaNaSalaECaiTentandoVoltar() = runTest {
        val rig = Rig(this)
        rig.room.join("K7M2QX", "Ana"); runCurrent()
        connectGuest(rig, 0, 0)
        assertEquals(RoomState.InRoom("K7M-2QX"), rig.room.state.value)
        rig.peers.created[0].events.onDisconnected()
        assertEquals(RoomState.Reconnecting("K7M-2QX", 1), rig.room.state.value)
        rig.room.leave()
    }

    @Test
    fun voltaParaASalaComOMesmoIdDepoisDaQueda() = runTest {
        val rig = Rig(this)
        rig.room.join("K7M2QX", "Ana"); runCurrent()
        val id = rig.room.guestSession!!.id
        connectGuest(rig, 0, 0)
        rig.peers.created[0].events.onDisconnected()
        advanceTimeBy(reconnectDelayMs(1) + 1); runCurrent()
        assertEquals(id, rig.room.guestSession!!.id)
        assertEquals(1, rig.channels[1].count("join", id))
        connectGuest(rig, 1, 1)
        assertEquals(RoomState.InRoom("K7M-2QX"), rig.room.state.value)
        rig.room.leave()
    }

    @Test
    fun depoisDeCincoTentativasSemSucessoDesiste() = runTest {
        val rig = Rig(this)
        rig.room.join("K7M2QX", "Ana"); runCurrent()
        connectGuest(rig, 0, 0)
        rig.peers.created[0].events.onDisconnected()
        repeat(MAX_RECONNECTS) {
            assertTrue(rig.room.state.value is RoomState.Reconnecting)
            advanceTimeBy(reconnectDelayMs(it + 1) + RECONNECT_FIND_ROOM_MS + 5_000); runCurrent()
        }
        assertEquals(RoomState.Failed(RoomFailure.Dropped), rig.room.state.value)
        assertEquals(1 + MAX_RECONNECTS, rig.channels.size)
    }

    @Test
    fun quemFoiRemovidoNaoTentaVoltar() = runTest {
        val rig = Rig(this)
        rig.room.join("K7M2QX", "Ana"); runCurrent()
        connectGuest(rig, 0, 0)
        // o aviso chega pelo canal de dados
        rig.peers.created[0].events.onMessage(PartyMessage.Kicked.toJson().toByteArray())
        rig.peers.created[0].events.onDisconnected()
        advanceTimeBy(60_000); runCurrent()
        assertEquals(RoomState.Failed(RoomFailure.Removed), rig.room.state.value)
        assertEquals(1, rig.channels.size)
    }

    @Test
    fun anfitriaoAceitaDeVoltaSemPedirDeNovoQuemJaEstavaNaSala() = runTest {
        val rig = Rig(this)
        rig.room.create(autoAccept = false)
        rig.join("b", "b", "Beto"); runCurrent()
        rig.room.approve("b"); runCurrent()
        rig.peers.created[0].events.onConnected()
        rig.peers.created[0].events.onDisconnected(); runCurrent()
        rig.join("b2", "b", "Beto"); runCurrent()
        val h = rig.room.state.value as RoomState.Hosting
        assertTrue(h.requests.isEmpty())
        assertEquals(2, rig.peers.created.size)
        rig.room.leave()
    }

    @Test
    fun salaNaoEncontradaDepoisDeUmMinuto() = runTest {
        val rig = Rig(this)
        rig.room.join("K7M2QX", "Ana"); runCurrent()
        advanceTimeBy(GUEST_FIND_ROOM_MS + 1); runCurrent()
        assertEquals(RoomState.Failed(RoomFailure.NotFound), rig.room.state.value)
    }

    @Test
    fun recusadoVirraDenied() = runTest {
        val rig = Rig(this)
        rig.room.join("K7M2QX", "Ana"); runCurrent()
        rig.channels.single().deliver(SignalMessage("host", "d1", "deny", rig.room.guestSession!!.id)); runCurrent()
        assertEquals(RoomState.Failed(RoomFailure.Denied), rig.room.state.value)
    }

    @Test
    fun sairFechaTudoEVoltaAoInicio() = runTest {
        val rig = Rig(this)
        rig.room.create()
        assertNotNull(rig.room.hostSession)
        rig.room.leave()
        assertEquals(RoomState.Idle, rig.room.state.value)
        assertNull(rig.room.hostSession)
        assertTrue(rig.channels.single().closed)
    }
}
