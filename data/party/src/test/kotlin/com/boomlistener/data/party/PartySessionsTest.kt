// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakePeer(val events: PartyPeerEvents, val tag: Int) : PartyPeer {
    var closed = false
    var acceptedAnswer: String? = null
    var acceptedOffer: String? = null
    val sent = mutableListOf<ByteArray>()
    var open = true
    var failOffer = false
    override suspend fun createOffer(): String { if (failOffer) throw IllegalStateException("sem rede"); return "offer-$tag" }
    override suspend fun acceptOffer(offerSdp: String): String { acceptedOffer = offerSdp; return "answer-for-$offerSdp" }
    override suspend fun acceptAnswer(answerSdp: String) { acceptedAnswer = answerSdp }
    override fun send(data: ByteArray): Boolean { if (!open) return false; sent += data; return true }
    override val bufferedBytes: Long = 0
    override fun close() { if (!closed) { closed = true; events.onDisconnected() } }
}

private class FakePeers : PartyPeerFactory {
    val created = mutableListOf<FakePeer>()
    var failNextOffer = false
    override fun create(events: PartyPeerEvents): PartyPeer = FakePeer(events, created.size + 1).also { it.failOffer = failNextOffer; created += it }
}

private class FakeChannel : SignalChannel {
    var closed = false
    override fun close() { closed = true }
    val sent = mutableListOf<SignalMessage>()
    override fun send(type: String, guest: String, sdp: String?) { sent += SignalMessage("x", "id${sent.size}", type, guest, sdp) }
    fun count(type: String, guest: String? = null) = sent.count { it.type == type && (guest == null || it.guest == guest) }
}

private class HostEvents : HostListener {
    val log = mutableListOf<String>()
    override fun onGuestConnected(guest: String) { log += "connected:$guest" }
    override fun onGuestMessage(guest: String, data: ByteArray) { log += "msg:$guest:${String(data)}" }
    override fun onGuestLeft(guest: String) { log += "left:$guest" }
    override fun onGuestFailed(guest: String) { log += "failed:$guest" }
    override fun onJoinRequest(guest: String, name: String) { log += "request:$guest:$name" }
    override fun onJoinExpired(guest: String) { log += "expired:$guest" }
}

private class GuestEvents : GuestListener {
    val log = mutableListOf<String>()
    override fun onConnected() { log += "connected" }
    override fun onMessage(data: ByteArray) { log += "msg:${String(data)}" }
    override fun onDisconnected() { log += "disconnected" }
    override fun onFailed(roomNotFound: Boolean) { log += "failed:$roomNotFound" }
}

private fun fromGuest(type: String, guest: String, sdp: String? = null) = SignalMessage("guest", "m${System.nanoTime()}", type, guest, sdp)
private fun fromHost(type: String, guest: String, sdp: String? = null) = SignalMessage("host", "m${System.nanoTime()}", type, guest, sdp)

@OptIn(ExperimentalCoroutinesApi::class)
class PartySessionsTest {
    private class HostRig(scope: TestScope, maxGuests: Int = MAX_GUESTS) {
        val peers = FakePeers()
        val channel = FakeChannel()
        val events = HostEvents()
        lateinit var deliver: (SignalMessage) -> Unit
        val session = HostSession(scope, peers, { onSignal -> deliver = onSignal; channel }, events, maxGuests).also { it.start() }
    }

    private class GuestRig(scope: TestScope, id: String = "g1") {
        val peers = FakePeers()
        val channel = FakeChannel()
        val events = GuestEvents()
        lateinit var deliver: (SignalMessage) -> Unit
        val session = GuestSession(scope, peers, { onSignal -> deliver = onSignal; channel }, events, id = id).also { it.start() }
    }

    // ---- anfitrião ----

    @Test
    fun anfitriaoMandaOfertaAQuemEntraERepeteAteConectar() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromGuest("join", "g1"))
        runCurrent()
        assertEquals(1, rig.channel.count("offer", "g1"))
        assertEquals("offer-1", rig.channel.sent.last().sdp)

        advanceTimeBy(SIGNAL_RETRY_MS * 2 + 1)
        assertEquals(3, rig.channel.count("offer", "g1"))

        rig.deliver(fromGuest("answer", "g1", "ans"))
        runCurrent()
        assertEquals("ans", rig.peers.created[0].acceptedAnswer)

        rig.peers.created[0].events.onConnected()
        advanceTimeBy(SIGNAL_RETRY_MS * 3)
        assertEquals(3, rig.channel.count("offer", "g1")) // parou de repetir
        assertEquals(listOf("connected:g1"), rig.events.log)
        rig.session.stop()
    }

    @Test
    fun joinRepetidoNaoCriaOutraConexao() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromGuest("join", "g1"))
        runCurrent()
        rig.deliver(fromGuest("join", "g1"))
        runCurrent()
        assertEquals(1, rig.peers.created.size)
        rig.session.stop()
    }

    @Test
    fun respostaDuplicadaOuSemOfertaEIgnorada() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromGuest("answer", "g1", "cedo")) // ninguém entrou ainda
        runCurrent()
        assertTrue(rig.peers.created.isEmpty())
        rig.deliver(fromGuest("join", "g1")); runCurrent()
        rig.deliver(fromGuest("answer", "g1", "primeira")); runCurrent()
        rig.deliver(fromGuest("answer", "g1", "segunda")); runCurrent()
        assertEquals("primeira", rig.peers.created[0].acceptedAnswer)
        rig.session.stop()
    }

    @Test
    fun quintoConvidadoEhRecusado() = runTest {
        val rig = HostRig(this, maxGuests = 2)
        rig.deliver(fromGuest("join", "a")); rig.deliver(fromGuest("join", "b")); rig.deliver(fromGuest("join", "c"))
        runCurrent()
        assertEquals(2, rig.peers.created.size)
        assertEquals(0, rig.channel.count("offer", "c"))
        rig.session.stop()
    }

    @Test
    fun mensagensDoAnfitriaoIgnoramEcoEOutrosTipos() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromHost("offer", "g1", "x")) // o anfitrião não age sobre o que vem de "host"
        rig.deliver(fromGuest("lixo", "g1"))
        runCurrent()
        assertTrue(rig.peers.created.isEmpty())
        rig.session.stop()
    }

    @Test
    fun desisteDepoisDoLimiteEAvisaQueFalhou() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromGuest("join", "g1")); runCurrent()
        advanceTimeBy(HOST_GIVE_UP_MS + SIGNAL_RETRY_MS)
        runCurrent()
        assertTrue(rig.peers.created[0].closed)
        assertEquals(listOf("failed:g1"), rig.events.log)
        // e a vaga volta: outro join dele cria uma nova conexão
        rig.deliver(fromGuest("join", "g1")); runCurrent()
        assertEquals(2, rig.peers.created.size)
        rig.session.stop()
    }

    @Test
    fun falhaAoCriarAOfertaAvisaQueFalhou() = runTest {
        val rig = HostRig(this)
        rig.peers.failNextOffer = true
        rig.deliver(fromGuest("join", "g1")); runCurrent()
        assertEquals(listOf("failed:g1"), rig.events.log)
        assertEquals(0, rig.channel.count("offer"))
        rig.session.stop()
    }

    @Test
    fun mensagensEEnvioPassamPelosConectados() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromGuest("join", "a")); rig.deliver(fromGuest("join", "b")); runCurrent()
        rig.peers.created[0].events.onConnected()
        rig.peers.created[0].events.onMessage("oi".toByteArray())
        assertEquals(1, rig.session.broadcast("tudo".toByteArray())) // só "a" está conectado
        assertEquals(listOf("tudo"), rig.peers.created[0].sent.map { String(it) })
        assertTrue(rig.peers.created[1].sent.isEmpty())
        assertTrue(rig.session.sendTo("a", "so".toByteArray()))
        assertFalse(rig.session.sendTo("b", "so".toByteArray()))
        assertEquals(listOf("a"), rig.session.connectedGuests)
        assertTrue(rig.events.log.contains("msg:a:oi"))
        rig.session.stop()
    }

    @Test
    fun convidadoQueSaiDepoisDeConectadoVira_left_ESemConectarVira_failed() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromGuest("join", "a")); rig.deliver(fromGuest("join", "b")); runCurrent()
        rig.peers.created[0].events.onConnected()
        rig.peers.created[0].events.onDisconnected()
        rig.peers.created[1].events.onDisconnected() // caiu antes de conectar
        assertEquals(listOf("connected:a", "left:a", "failed:b"), rig.events.log)
        rig.session.stop()
    }

    @Test
    fun pararFechaTudoESemAvisos() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromGuest("join", "a")); runCurrent()
        rig.peers.created[0].events.onConnected()
        rig.session.stop()
        assertTrue(rig.peers.created[0].closed)
        assertEquals(listOf("connected:a"), rig.events.log) // sem "left" por causa do stop
        rig.deliver(fromGuest("join", "z")); runCurrent()
        assertEquals(1, rig.peers.created.size)
    }

    @Test
    fun removerFechaAConexaoEAvisaEQuemFicaContinua() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromGuest("join", "a")); rig.deliver(fromGuest("join", "b")); runCurrent()
        rig.peers.created[0].events.onConnected(); rig.peers.created[1].events.onConnected()
        rig.session.kick("a")
        assertTrue(rig.peers.created[0].closed); assertFalse(rig.peers.created[1].closed)
        assertEquals(listOf("connected:a", "connected:b", "left:a"), rig.events.log)
        assertEquals(listOf("b"), rig.session.connectedGuests)
        rig.session.kick("a") // de novo: nada
        assertEquals(3, rig.events.log.size)
        // com o mesmo código ele consegue pedir de novo (por isso existe o rekey)
        rig.deliver(fromGuest("join", "a")); runCurrent()
        assertEquals(3, rig.peers.created.size)
        rig.session.stop()
    }

    @Test
    fun removerQuemAindaNaoConectouVira_failed() = runTest {
        val rig = HostRig(this)
        rig.deliver(fromGuest("join", "a")); runCurrent()
        rig.session.kick("a")
        assertEquals(listOf("failed:a"), rig.events.log)
        rig.session.stop()
    }

    @Test
    fun redefinirCodigoFechaOPontoAntigoEMantemOsConectados() = runTest {
        val old = FakeChannel(); val novo = FakeChannel()
        val peers = FakePeers(); val events = HostEvents()
        lateinit var deliverOld: (SignalMessage) -> Unit
        lateinit var deliverNew: (SignalMessage) -> Unit
        val s = HostSession(this, peers, { cb -> deliverOld = cb; old }, events)
        s.start()
        deliverOld(fromGuest("join", "a")); runCurrent()
        peers.created[0].events.onConnected()

        s.rekey { cb -> deliverNew = cb; novo }
        assertTrue(old.closed); assertFalse(novo.closed)
        assertFalse(peers.created[0].closed) // quem já estava dentro fica
        assertEquals(listOf("a"), s.connectedGuests)

        deliverNew(fromGuest("join", "c")); runCurrent() // o código novo funciona
        assertEquals(2, peers.created.size)
        assertEquals(1, novo.count("offer", "c"))
        s.stop()
        assertTrue(novo.closed)
    }

    @Test
    fun comAprovacaoOPedidoEsperaEASoOfertaVemDepoisDeAceitar() = runTest {
        val rig = HostRig(this)
        rig.session.setAutoAccept(false)
        rig.deliver(SignalMessage("guest", "m1", "join", "a", "Rilcle")); runCurrent()
        rig.deliver(SignalMessage("guest", "m2", "join", "a", "Rilcle")); runCurrent() // repetição: não duplica
        assertEquals(listOf("request:a:Rilcle"), rig.events.log)
        assertEquals(0, rig.channel.count("offer"))
        rig.session.approve("a"); runCurrent()
        assertEquals(1, rig.channel.count("offer", "a"))
        rig.session.approve("a") // já aceito: nada
        assertEquals(1, rig.peers.created.size)
        rig.session.stop()
    }

    @Test
    fun recusarAvisaOConvidadoENaoCriaConexao() = runTest {
        val rig = HostRig(this)
        rig.session.setAutoAccept(false)
        rig.deliver(SignalMessage("guest", "m1", "join", "a", "Ana")); runCurrent()
        rig.session.deny("a"); runCurrent()
        assertEquals(1, rig.channel.count("deny", "a"))
        assertEquals(0, rig.peers.created.size)
        rig.session.stop()
    }

    @Test
    fun ligarOAutoAceitarAdmiteQuemEstavaEsperando() = runTest {
        val rig = HostRig(this)
        rig.session.setAutoAccept(false)
        rig.deliver(SignalMessage("guest", "m1", "join", "a", "Ana")); rig.deliver(SignalMessage("guest", "m2", "join", "b", "Beto")); runCurrent()
        rig.session.setAutoAccept(true); runCurrent()
        assertEquals(1, rig.channel.count("offer", "a")); assertEquals(1, rig.channel.count("offer", "b"))
        rig.session.stop()
    }

    @Test
    fun pedidoSemRespostaCaducaDepoisDeUmMinuto() = runTest {
        val rig = HostRig(this)
        rig.session.setAutoAccept(false)
        rig.deliver(SignalMessage("guest", "m1", "join", "a", "Ana")); runCurrent()
        advanceTimeBy(GUEST_FIND_ROOM_MS + 1); runCurrent()
        assertEquals(listOf("request:a:Ana", "expired:a"), rig.events.log)
        rig.session.approve("a"); runCurrent() // tarde demais: nada
        assertEquals(0, rig.channel.count("offer"))
        rig.session.stop()
    }

    @Test
    fun salaCheiaRecusaEmVezDeIgnorar() = runTest {
        val rig = HostRig(this, maxGuests = 1)
        rig.deliver(fromGuest("join", "a")); runCurrent()
        rig.deliver(fromGuest("join", "b")); runCurrent()
        assertEquals(1, rig.channel.count("deny", "b"))
        rig.session.stop()
    }

    @Test
    fun convidadoMandaONomeNoPedidoEPara_aoSerRecusado() = runTest {
        val peers = FakePeers(); val channel = FakeChannel(); val events = GuestEvents()
        lateinit var deliver: (SignalMessage) -> Unit
        val s = GuestSession(this, peers, { cb -> deliver = cb; channel }, events, id = "g1", name = "Ana").also { it.start() }
        runCurrent()
        assertEquals("Ana", channel.sent.first { it.type == "join" }.sdp)
        deliver(SignalMessage("host", "d1", "deny", "g1")); runCurrent()
        assertTrue(peers.created[0].closed)
        assertTrue(events.log.any { it.contains("failed") }) // onDenied padrão cai em onFailed
        val joins = channel.count("join", "g1")
        advanceTimeBy(20_000); runCurrent()
        assertEquals(joins, channel.count("join", "g1")) // parou de pedir
        s.stop()
    }

    // ---- convidado ----

    @Test
    fun convidadoPedeParaEntrarAteAOfertaChegar() = runTest {
        val rig = GuestRig(this)
        runCurrent()
        advanceTimeBy(SIGNAL_RETRY_MS * 2 + 1)
        assertEquals(3, rig.channel.count("join", "g1"))

        rig.deliver(fromHost("offer", "g1", "ofer"))
        runCurrent()
        assertEquals("ofer", rig.peers.created[0].acceptedOffer)
        assertEquals(1, rig.channel.count("answer", "g1"))
        assertEquals("answer-for-ofer", rig.channel.sent.last().sdp)

        advanceTimeBy(SIGNAL_RETRY_MS * 2 + 1)
        assertEquals(3, rig.channel.count("join", "g1")) // parou de pedir
        assertEquals(3, rig.channel.count("answer", "g1")) // repete a resposta

        rig.peers.created[0].events.onConnected()
        advanceTimeBy(SIGNAL_RETRY_MS * 3)
        assertEquals(3, rig.channel.count("answer", "g1")) // e para ao conectar
        assertEquals(listOf("connected"), rig.events.log)
        rig.session.stop()
    }

    @Test
    fun ofertaDeOutroConvidadoOuRepetidaEIgnorada() = runTest {
        val rig = GuestRig(this)
        runCurrent()
        rig.deliver(fromHost("offer", "outro", "x")); runCurrent()
        assertNull(rig.peers.created[0].acceptedOffer)
        rig.deliver(fromHost("offer", "g1", "primeira")); runCurrent()
        rig.deliver(fromHost("offer", "g1", "segunda")); runCurrent()
        assertEquals("primeira", rig.peers.created[0].acceptedOffer)
        rig.session.stop()
    }

    @Test
    fun salaNaoEncontradaDepoisDe60s() = runTest {
        val rig = GuestRig(this)
        advanceTimeBy(GUEST_FIND_ROOM_MS + SIGNAL_RETRY_MS)
        runCurrent()
        assertEquals(listOf("failed:true"), rig.events.log)
        assertTrue(rig.peers.created[0].closed)
    }

    @Test
    fun naoConectarDepoisDaRespostaVira_failed_semSala() = runTest {
        val rig = GuestRig(this)
        runCurrent()
        rig.deliver(fromHost("offer", "g1", "ofer")); runCurrent()
        advanceTimeBy(GUEST_CONNECT_MS + SIGNAL_RETRY_MS)
        runCurrent()
        assertEquals(listOf("failed:false"), rig.events.log)
    }

    @Test
    fun quedaDepoisDeConectadoEMensagensDoAnfitriao() = runTest {
        val rig = GuestRig(this)
        runCurrent()
        rig.deliver(fromHost("offer", "g1", "ofer")); runCurrent()
        val peer = rig.peers.created[0]
        peer.events.onConnected()
        peer.events.onMessage("play".toByteArray())
        assertTrue(rig.session.send("pong".toByteArray()))
        peer.events.onDisconnected()
        assertEquals(listOf("connected", "msg:play", "disconnected"), rig.events.log)
    }

    @Test
    fun pararNaoGeraAvisos() = runTest {
        val rig = GuestRig(this)
        runCurrent()
        rig.session.stop()
        advanceTimeBy(GUEST_FIND_ROOM_MS * 2)
        runCurrent()
        assertTrue(rig.events.log.isEmpty())
        assertTrue(rig.peers.created[0].closed)
    }
}
