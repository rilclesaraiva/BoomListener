// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.party

import com.boomlistener.data.party.AudioState
import com.boomlistener.data.party.AudioStreamLauncher
import com.boomlistener.data.party.CatalogEntry
import com.boomlistener.data.party.PartyAudioOut
import com.boomlistener.data.party.PartyEngine
import com.boomlistener.data.party.PartyPeer
import com.boomlistener.data.party.PartyPeerFactory
import com.boomlistener.data.party.RoomFailure
import com.boomlistener.data.party.RoomState
import com.boomlistener.data.party.SignalChannel
import com.boomlistener.data.party.SignalMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class NoPeer : PartyPeer {
    override suspend fun createOffer() = "o"
    override suspend fun acceptOffer(offerSdp: String) = "a"
    override suspend fun acceptAnswer(answerSdp: String) {}
    override fun send(data: ByteArray) = true
    override val bufferedBytes: Long = 0
    override fun close() {}
}

private class Channel(val code: String, val role: String, val deliver: (SignalMessage) -> Unit) : SignalChannel {
    val sent = mutableListOf<SignalMessage>()
    override fun send(type: String, guest: String, sdp: String?) { sent += SignalMessage(role, "i${sent.size}", type, guest, sdp) }
}

private class NoAudio : PartyAudioOut {
    override val state = AudioState.Idle
    override fun startStream(id: Int, positionMs: Long) {}
    override fun onPacket(bytes: ByteArray) {}
    override fun positionMs() = 0L
    override fun skipBefore(positionMs: Long) {}
    override fun setSpeed(speed: Float) {}
    override fun setPaused(paused: Boolean) {}
}

@OptIn(ExperimentalCoroutinesApi::class)
class PartyViewModelTest {
    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private class Rig(scope: TestScope, var prepared: Int = 0) {
        val channels = mutableListOf<Channel>()
        val engine = PartyEngine(
            scope = scope,
            peers = PartyPeerFactory { NoPeer() },
            signaling = { code, role, cb -> Channel(code, role, cb).also { channels += it } },
            newCode = { "K7M2QX" },
            ownCatalog = { emptyList() },
            audioFactory = { NoAudio() },
            launcherFactory = { _, _ -> AudioStreamLauncher { _, _, _ -> AutoCloseable { } } },
        )
        val vm = PartyViewModel(engine, defaultName = "Pixel 9", prepare = { prepared++ })
    }

    private fun entry(title: String, artist: String = "Artista", album: String = "Álbum") =
        CatalogEntry("x", title, title, artist, album, 1000)

    @Test
    fun semNomeUsaOModeloDoAparelhoComNomeUsaOQueFoiDigitado() = runTest {
        val vm = Rig(this).vm
        assertEquals("Pixel 9", vm.effectiveName())
        vm.setName("  Rilcle ")
        assertEquals("Rilcle", vm.effectiveName())
        vm.setName("   ")
        assertEquals("Pixel 9", vm.effectiveName())
    }

    @Test
    fun nomeECodigoTemLimiteDeTamanho() = runTest {
        val vm = Rig(this).vm
        vm.setName("x".repeat(100)); vm.setCode("y".repeat(100))
        assertEquals(24, vm.form.value.name.length)
        assertEquals(12, vm.form.value.code.length)
    }

    private class SawIdle : Exception()
    private class SawJoining : Exception()
    private class SawFailed : Exception()
    private class SawInRoom : Exception()
    private class SawHostingOther : Exception()
    private class PreparedWrong : Exception()

    @Test
    fun diagnosticoDireto() = runTest {
        val rig = Rig(this)
        rig.engine.create()
        runCurrent()
        rig.engine.leave()
    }

    @Test
    fun diagnostico() = runTest {
        val rig = Rig(this)
        rig.vm.create()
        runCurrent()
        if (rig.prepared != 1) throw PreparedWrong()
        when (val st = rig.vm.state.value) {
            RoomState.Idle -> throw SawIdle()
            is RoomState.Joining -> throw SawJoining()
            is RoomState.Failed -> throw SawFailed()
            is RoomState.InRoom -> throw SawInRoom()
            is RoomState.Hosting -> if (st != RoomState.Hosting("K7M-2QX")) throw SawHostingOther()
        }
        rig.vm.leave()
    }

    @Test
    fun criarEntregaAsMusicasAoMotorEAbreASala() = runTest {
        val rig = Rig(this)
        rig.vm.create()
        runCurrent()
        assertEquals(1, rig.prepared)
        assertEquals(RoomState.Hosting("K7M-2QX"), rig.vm.state.value)
        assertEquals("host", rig.channels.single().role)
        rig.vm.leave()
        assertEquals(RoomState.Idle, rig.vm.state.value)
    }

    @Test
    fun entrarMandaONomeEfetivoNoPedido() = runTest {
        val rig = Rig(this)
        rig.vm.selectTab(PartyTab.Join)
        rig.vm.setCode("k7m-2qx")
        rig.vm.join()
        runCurrent()
        assertEquals(1, rig.prepared)
        assertEquals(RoomState.Joining("K7M-2QX"), rig.vm.state.value)
        assertEquals("Pixel 9", rig.channels.single().sent.first { it.type == "join" }.sdp)
        rig.vm.leave()
    }

    @Test
    fun codigoRuimViraFalhaEFecharOAvisaVoltaAoInicio() = runTest {
        val rig = Rig(this)
        rig.vm.setCode("abc")
        rig.vm.join()
        runCurrent()
        assertEquals(RoomState.Failed(RoomFailure.BadCode), rig.vm.state.value)
        rig.vm.dismissFailure()
        assertEquals(RoomState.Idle, rig.vm.state.value)
    }

    @Test
    fun fecharAvisoForaDeFalhaNaoMexeNaSala() = runTest {
        val rig = Rig(this)
        rig.vm.create()
        runCurrent()
        rig.vm.dismissFailure()
        assertEquals(RoomState.Hosting("K7M-2QX"), rig.vm.state.value)
        rig.vm.leave()
    }

    @Test
    fun buscaAchaPorTituloArtistaEAlbumSemDiferenciarMaiusculas() = runTest {
        val vm = Rig(this).vm
        val all = listOf(entry("Bohemian Rhapsody", "Queen", "A Night at the Opera"), entry("Roxanne", "The Police", "Outlandos"))
        assertEquals(2, vm.matches(all, "  ").size)
        assertEquals(listOf("Roxanne"), vm.matches(all, "POLICE").map { it.title })
        assertEquals(listOf("Bohemian Rhapsody"), vm.matches(all, "opera").map { it.title })
        assertTrue(vm.matches(all, "zzz").isEmpty())
    }

    @Test
    fun listaMostradaTemLimite() = runTest {
        val vm = Rig(this).vm
        val all = (1..500).map { entry("Música $it") }
        assertEquals(60, vm.matches(all, "").size)
    }
}
