// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class EngPeer(val events: PartyPeerEvents, val tag: Int) : PartyPeer {
    var closed = false
    val sent = mutableListOf<ByteArray>()
    override suspend fun createOffer() = "offer-$tag"
    override suspend fun acceptOffer(offerSdp: String) = "answer-$tag"
    override suspend fun acceptAnswer(answerSdp: String) {}
    override fun send(data: ByteArray): Boolean { sent += data; return true }
    override val bufferedBytes: Long = 0
    override fun close() { if (!closed) { closed = true; events.onDisconnected() } }
    fun messages() = sent.filterNot { isAudioPacket(it) }.mapNotNull { parsePartyMessage(String(it, Charsets.UTF_8)) }
}

private class EngPeers : PartyPeerFactory {
    val created = mutableListOf<EngPeer>()
    override fun create(events: PartyPeerEvents): PartyPeer = EngPeer(events, created.size + 1).also { created += it }
}

private class EngChannel(val code: String, val role: String, val deliver: (SignalMessage) -> Unit) : SignalChannel {
    val sent = mutableListOf<SignalMessage>()
    override fun send(type: String, guest: String, sdp: String?) { sent += SignalMessage(role, "i${sent.size}", type, guest, sdp) }
}

private class EngAudio(val onState: (AudioState) -> Unit) : PartyAudioOut {
    override var state = AudioState.Idle
    var released = false
    var position = 0L
    val streams = mutableListOf<Pair<Int, Long>>()
    val packets = mutableListOf<ByteArray>()
    var pausedNow = false
    override fun startStream(id: Int, positionMs: Long) { streams += id to positionMs }
    override fun onPacket(bytes: ByteArray) { packets += bytes }
    override fun positionMs() = position
    override fun skipBefore(positionMs: Long) {}
    override fun setSpeed(speed: Float) {}
    override fun setPaused(paused: Boolean) { pausedNow = paused }
    override fun release() { released = true }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PartyEngineTest {
    private class Rig(scope: TestScope, catalog: List<CatalogEntry>) {
        val peers = EngPeers()
        val channels = mutableListOf<EngChannel>()
        val audios = mutableListOf<EngAudio>()
        val launched = mutableListOf<Triple<String, Long, Int>>()
        val closedLaunches = mutableListOf<String>()
        var clock = 1_000L
        val engine = PartyEngine(
            scope = scope,
            peers = peers,
            signaling = { code, role, cb -> EngChannel(code, role, cb).also { channels += it } },
            newCode = { "K7M2QX" },
            ownCatalog = { catalog },
            audioFactory = { onState -> EngAudio(onState).also { audios += it } },
            launcherFactory = { _, _ ->
                AudioStreamLauncher { key, start, stream ->
                    launched += Triple(key, start, stream)
                    AutoCloseable { closedLaunches += key }
                }
            },
            now = { clock },
        )

        fun join(id: String, name: String = "Ana") =
            channels.last().deliver(SignalMessage("guest", "j$id${System.nanoTime()}", "join", id, name))
    }

    private fun entry(key: String, title: String = key) = CatalogEntry("", key, title, "Artista", "Álbum", 180_000)
    private fun guestCatalogBytes(vararg keys: String) =
        PartyMessage.Catalog(keys.map { CatalogEntry("x", it, it, "A", "B", 1000) }).toJson().toByteArray()

    @Test
    fun criarPublicaOCatalogoDoAnfitriaoComODonoCerto() = runTest {
        val rig = Rig(this, listOf(entry("a"), entry("b")))
        assertEquals("K7M-2QX", rig.engine.create())
        assertEquals(listOf("host", "host"), rig.engine.catalog.value.map { it.ownerId })
        rig.engine.leave()
    }

    @Test
    fun pedirMusicaDoAnfitriaoTransmiteEOuveOMesmoFluxo() = runTest {
        val rig = Rig(this, listOf(entry("a")))
        rig.engine.create()
        rig.engine.request("host", "a")
        assertEquals(listOf(Triple("a", 0L, 1)), rig.launched)
        assertEquals(listOf(1 to 0L), rig.audios.single().streams) // o anfitrião ouve pelo caminho dos convidados
        assertEquals(NowPlaying("host", "a", true), rig.engine.nowPlaying.value)
        rig.engine.leave()
    }

    @Test
    fun musicaDeConvidadoMandaSourceAoDonoERepassaOAudioATodosInclusiveAoAnfitriao() = runTest {
        val rig = Rig(this, listOf(entry("a")))
        rig.engine.create()
        rig.join("g1"); runCurrent()
        val peer = rig.peers.created.single()
        peer.events.onConnected()
        peer.events.onMessage(guestCatalogBytes("m1", "m2"))
        assertEquals(setOf("a", "m1", "m2"), rig.engine.catalog.value.map { it.trackKey }.toSet())
        assertEquals("g1", rig.engine.catalog.value.first { it.trackKey == "m1" }.ownerId)

        rig.engine.request("g1", "m1")
        val source = peer.messages().filterIsInstance<PartyMessage.Source>().single()
        assertEquals("m1", source.trackKey)
        assertEquals(0, rig.launched.size) // quem transmite é o convidado

        val packet = AudioPacket.Frame(source.stream, 0, 0, 23, ByteArray(10)).encode()
        peer.events.onMessage(packet)
        assertTrue(rig.audios.single().packets.any { it.contentEquals(packet) })
        assertTrue(peer.sent.any { it.contentEquals(packet) }) // volta ao dono também
        rig.engine.leave()
    }

    @Test
    fun fimDaFaixaDoAnfitriaoPassaParaAProximaDaFila() = runTest {
        val rig = Rig(this, listOf(entry("a"), entry("b")))
        rig.engine.create()
        rig.engine.request("host", "a")
        rig.engine.request("host", "b")
        assertEquals(1, rig.engine.queue.value.size)
        rig.audios.single().onState(AudioState.Ended)
        assertEquals(listOf("a", "b"), rig.launched.map { it.first })
        assertEquals(NowPlaying("host", "b", true), rig.engine.nowPlaying.value)
        rig.engine.leave()
    }

    @Test
    fun pausarEPularSoValemParaOAnfitriao() = runTest {
        val rig = Rig(this, listOf(entry("a"), entry("b")))
        rig.engine.create()
        rig.engine.request("host", "a"); rig.engine.request("host", "b")
        rig.audios.single().position = 5_000
        rig.engine.pause()
        assertEquals(NowPlaying("host", "a", false), rig.engine.nowPlaying.value)
        assertTrue(rig.audios.single().pausedNow)
        rig.engine.resume()
        assertTrue(!rig.audios.single().pausedNow)
        rig.engine.skip()
        assertEquals("b", rig.engine.nowPlaying.value?.trackKey)
        rig.engine.leave()
    }

    @Test
    fun pausaLocalDoAnfitriaoNaoPausaASala() = runTest {
        val rig = Rig(this, listOf(entry("a")))
        rig.engine.create()
        rig.engine.request("host", "a")
        rig.engine.setLocalPaused(true) // o Android tirou o foco (ligação): só o som daqui para
        assertTrue(rig.audios.single().pausedNow)
        assertTrue(rig.engine.localPaused.value)
        assertEquals(NowPlaying("host", "a", true), rig.engine.nowPlaying.value) // a sala segue tocando para os outros
        rig.engine.setPlaying(true) // "tocar" depois disso volta só daqui, sem mexer na sala
        assertTrue(!rig.engine.localPaused.value)
        assertEquals(NowPlaying("host", "a", true), rig.engine.nowPlaying.value)
        rig.engine.leave()
    }

    @Test
    fun codigoNovoAvisaQuemEstaDentro() = runTest {
        val rig = Rig(this, emptyList())
        rig.engine.create()
        rig.join("g1"); runCurrent()
        val peer = rig.peers.created.single()
        peer.events.onConnected()
        assertEquals("K7M-2QX", rig.engine.resetCode()) // o gerador é fixo no teste
        assertTrue(peer.messages().any { it is PartyMessage.RoomCode })
        rig.engine.leave()
    }

    @Test
    fun listaDeNomesChegaAoAnfitriaoEAosConvidados() = runTest {
        val rig = Rig(this, emptyList())
        rig.engine.create(name = "Pixel")
        rig.join("g1", "Ana"); runCurrent()
        val peer = rig.peers.created.single()
        assertEquals(mapOf("host" to "Pixel"), rig.engine.roster.value) // ainda não conectou
        peer.events.onConnected(); runCurrent()
        assertEquals(mapOf("host" to "Pixel", "g1" to "Ana"), rig.engine.roster.value)
        val roster = peer.messages().filterIsInstance<PartyMessage.Roster>().last()
        assertEquals(listOf(RosterEntry("host", "Pixel"), RosterEntry("g1", "Ana")), roster.people)
        assertEquals("host", rig.engine.selfId)
        rig.engine.leave()
        assertTrue(rig.engine.roster.value.isEmpty())
    }

    @Test
    fun convidadoRecebeANomesEConheceOProprioId() = runTest {
        val rig = Rig(this, emptyList())
        rig.engine.join("K7M-2QX", "Ana"); runCurrent()
        val guestId = rig.channels.single().sent.first { it.type == "join" }.guest
        assertEquals(guestId, rig.engine.selfId)
        rig.channels.single().deliver(SignalMessage("host", "o1", "offer", guestId, "offer-x")); runCurrent()
        val peer = rig.peers.created.single()
        peer.events.onConnected()
        peer.events.onMessage(PartyMessage.Roster(listOf(RosterEntry("host", "Pixel"), RosterEntry(guestId, "Ana"))).toJson().toByteArray())
        assertEquals(mapOf("host" to "Pixel", guestId to "Ana"), rig.engine.roster.value)
        rig.engine.leave()
    }

    @Test
    fun sairSoltaOAudioELimpaTudo() = runTest {
        val rig = Rig(this, listOf(entry("a")))
        rig.engine.create()
        rig.engine.request("host", "a")
        rig.engine.leave()
        assertTrue(rig.audios.single().released)
        assertEquals(RoomState.Idle, rig.engine.state.value)
        assertTrue(rig.engine.catalog.value.isEmpty())
        assertEquals(null, rig.engine.nowPlaying.value)
        assertEquals(listOf("a"), rig.closedLaunches)
    }

    @Test
    fun convidadoEntraPublicaOCatalogoESegueOAnfitriao() = runTest {
        val rig = Rig(this, listOf(entry("mine")))
        rig.engine.join("K7M-2QX", "Ana"); runCurrent()
        val guestId = rig.channels.single().sent.first { it.type == "join" }.guest
        rig.channels.single().deliver(SignalMessage("host", "o1", "offer", guestId, "offer-x")); runCurrent()
        val peer = rig.peers.created.single()
        peer.events.onConnected()
        val sent = peer.messages()
        assertTrue(sent.any { it is PartyMessage.Hello && it.name == "Ana" })
        assertTrue(sent.any { it is PartyMessage.Catalog && it.entries.any { e -> e.trackKey == "mine" } })

        peer.events.onMessage(PartyMessage.Play("host", "a", 0, 1_000, 3).toJson().toByteArray())
        assertEquals(listOf(3 to 0L), rig.audios.single().streams)
        assertEquals(NowPlaying("host", "a", true), rig.engine.nowPlaying.value)

        // pedir uma música é mandar o pedido ao anfitrião
        rig.engine.request("host", "a")
        assertTrue(peer.messages().any { it is PartyMessage.Request })

        // o anfitrião pede que eu transmita uma faixa minha
        peer.events.onMessage(PartyMessage.Source("mine", 0, 4).toJson().toByteArray())
        assertEquals(listOf(Triple("mine", 0L, 4)), rig.launched)
        rig.engine.leave()
        assertTrue(rig.audios.single().released)
        assertEquals(listOf("mine"), rig.closedLaunches)
    }

    @Test
    fun codigoInvalidoNaoDeixaAudioPreso() = runTest {
        val rig = Rig(this, emptyList())
        rig.engine.join("abc", "Ana")
        assertEquals(RoomState.Failed(RoomFailure.BadCode), rig.engine.state.value)
        assertTrue(rig.audios.single().released)
    }

    @Test
    fun quedaDoConvidadoSoltaOAudio() = runTest {
        val rig = Rig(this, emptyList())
        rig.engine.join("K7M2QX", "Ana"); runCurrent()
        val guestId = rig.channels.single().sent.first { it.type == "join" }.guest
        rig.channels.single().deliver(SignalMessage("host", "o1", "offer", guestId, "offer-x")); runCurrent()
        rig.peers.created.single().events.onConnected()
        rig.peers.created.single().events.onDisconnected()
        // cai: tenta voltar e mantém o áudio (parado) até desistir
        assertTrue(rig.engine.state.value is RoomState.Reconnecting)
        assertTrue(!rig.audios.single().released)
        repeat(MAX_RECONNECTS) {
            advanceTimeBy(reconnectDelayMs(it + 1) + RECONNECT_FIND_ROOM_MS + 5_000); runCurrent()
        }
        assertEquals(RoomState.Failed(RoomFailure.Dropped), rig.engine.state.value)
        assertTrue(rig.audios.single().released)
    }
}
