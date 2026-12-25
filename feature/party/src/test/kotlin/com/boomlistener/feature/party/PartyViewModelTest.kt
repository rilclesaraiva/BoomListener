// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.party

import com.boomlistener.data.party.PartyPeer
import com.boomlistener.data.party.PartyPeerFactory
import com.boomlistener.data.party.PartyRoom
import com.boomlistener.data.party.RoomFailure
import com.boomlistener.data.party.RoomState
import com.boomlistener.data.party.SignalChannel
import com.boomlistener.data.party.SignalMessage
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

class PartyViewModelTest {
    private fun rig(scope: TestScope): Pair<PartyViewModel, MutableList<Channel>> {
        val channels = mutableListOf<Channel>()
        val room = PartyRoom(
            scope,
            PartyPeerFactory { NoPeer() },
            { code, role, cb -> Channel(code, role, cb).also { channels += it } },
            newCode = { "K7M2QX" },
        )
        return PartyViewModel(room, defaultName = "Pixel 9") to channels
    }

    @Test
    fun semNomeUsaOModeloDoAparelhoComNomeUsaOQueFoiDigitado() = runTest {
        val (vm, _) = rig(this)
        assertEquals("Pixel 9", vm.effectiveName())
        vm.setName("  Rilcle ")
        assertEquals("Rilcle", vm.effectiveName())
        vm.setName("   ")
        assertEquals("Pixel 9", vm.effectiveName())
    }

    @Test
    fun nomeECodigoTemLimiteDeTamanho() = runTest {
        val (vm, _) = rig(this)
        vm.setName("x".repeat(100)); vm.setCode("y".repeat(100))
        assertEquals(24, vm.form.value.name.length)
        assertEquals(12, vm.form.value.code.length)
    }

    @Test
    fun criarAbreASalaComCodigo() = runTest {
        val (vm, channels) = rig(this)
        vm.create()
        assertEquals("K7M-2QX", (vm.state.value as RoomState.Hosting).code)
        assertEquals("host", channels.single().role)
        vm.leave()
        assertEquals(RoomState.Idle, vm.state.value)
    }

    @Test
    fun entrarMandaONomeEfetivoNoPedido() = runTest {
        val (vm, channels) = rig(this)
        vm.selectTab(PartyTab.Join)
        vm.setCode("k7m-2qx")
        vm.join()
        runCurrent()
        assertEquals(RoomState.Joining("K7M-2QX"), vm.state.value)
        assertEquals("Pixel 9", channels.single().sent.first { it.type == "join" }.sdp)
        vm.leave()
    }

    @Test
    fun codigoRuimViraFalhaEFecharOAvisaVoltaAoInicio() = runTest {
        val (vm, _) = rig(this)
        vm.setCode("abc")
        vm.join()
        assertEquals(RoomState.Failed(RoomFailure.BadCode), vm.state.value)
        vm.dismissFailure()
        assertEquals(RoomState.Idle, vm.state.value)
    }

    @Test
    fun fecharAvisoForaDeFalhaNaoMexeNaSala() = runTest {
        val (vm, _) = rig(this)
        vm.create()
        vm.dismissFailure()
        assertTrue(vm.state.value is RoomState.Hosting)
        vm.leave()
    }
}
