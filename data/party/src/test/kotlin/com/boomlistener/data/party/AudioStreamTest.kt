// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioStreamTest {
    private fun frame(stream: Int, index: Int, pos: Long = index * 23L, dur: Int = 23, size: Int = 400) =
        AudioPacket.Frame(stream, index, pos, dur, ByteArray(size) { (it + index).toByte() })

    // ---- pacote ----

    @Test
    fun quadroVoltaIgual() {
        val f = frame(7, 1234, pos = 3_600_000L, dur = 21)
        val bytes = f.encode()
        assertTrue(isAudioPacket(bytes))
        val back = decodeAudioPacket(bytes) as AudioPacket.Frame
        assertEquals(7, back.stream); assertEquals(1234, back.index)
        assertEquals(3_600_000L, back.positionMs); assertEquals(21, back.durationMs)
        assertArrayEquals(f.data, back.data)
    }

    @Test
    fun fimVoltaIgual() {
        val back = decodeAudioPacket(AudioPacket.End(3, 99).encode())
        assertEquals(AudioPacket.End(3, 99), back)
    }

    @Test
    fun jsonNaoEPacoteDeAudio() {
        val json = PartyMessage.Pause(1, 2).toJson().toByteArray()
        assertFalse(isAudioPacket(json))
        assertNull(decodeAudioPacket(json))
        assertFalse(isAudioPacket(ByteArray(0)))
    }

    @Test
    fun pacotesQuebradosSaoRecusados() {
        val ok = frame(1, 1).encode()
        assertNull(decodeAudioPacket(ok.copyOf(10))) // curto
        assertNull(decodeAudioPacket(ok.copyOf(AUDIO_HEADER_SIZE))) // sem dados
        assertNull(decodeAudioPacket(ByteArray(AUDIO_HEADER_SIZE + AUDIO_MAX_FRAME + 1) { if (it == 0) AUDIO_FRAME else 1 })) // grande
        assertNull(decodeAudioPacket(frame(1, 1, dur = 0).encode())) // duração zero
        assertNull(decodeAudioPacket(AudioPacket.End(1, 1).encode().copyOf(5)))
        assertNull(decodeAudioPacket(byteArrayOf(0x55, 1, 2)))
    }

    // ---- fila ----

    @Test
    fun filaGuardaEmOrdemEContaOTempo() {
        val b = StreamBuffer(); b.startStream(1)
        assertTrue(b.add(frame(1, 0))); assertTrue(b.add(frame(1, 1)))
        assertEquals(46L, b.buffered)
        assertEquals(0L, b.nextPositionMs)
        assertEquals(0, b.poll()!!.index)
        assertEquals(23L, b.buffered)
    }

    @Test
    fun filaIgnoraFluxoAntigoRepetidoEForaDeOrdem() {
        val b = StreamBuffer(); b.startStream(2)
        assertFalse(b.add(frame(1, 0)))
        assertTrue(b.add(frame(2, 5)))
        assertFalse(b.add(frame(2, 5)))
        assertFalse(b.add(frame(2, 4)))
        assertTrue(b.add(frame(2, 6)))
        assertEquals(2, b.poll()?.let { 2 })
    }

    @Test
    fun novoFluxoEsqueceOAnteriorEFimSoValeParaOFluxoAtual() {
        val b = StreamBuffer(); b.startStream(1)
        b.add(frame(1, 0))
        b.startStream(2)
        assertEquals(0L, b.buffered); assertNull(b.poll())
        assertFalse(b.end(AudioPacket.End(1, 1)))
        assertTrue(b.end(AudioPacket.End(2, 0)))
        assertTrue(b.finished)
        assertFalse(b.add(frame(2, 0))) // depois do fim não entra
    }

    @Test
    fun terminouSoDepoisDeTocarTudo() {
        val b = StreamBuffer(); b.startStream(1)
        b.add(frame(1, 0)); b.end(AudioPacket.End(1, 1))
        assertFalse(b.finished)
        b.poll()
        assertTrue(b.finished)
    }

    @Test
    fun descartaOQueFicouParaTras() {
        val b = StreamBuffer(); b.startStream(1)
        for (i in 0 until 10) b.add(frame(1, i)) // posições 0, 23, 46 ...
        assertEquals(4, b.dropBefore(80)) // 0, 23, 46, 69
        assertEquals(6 * 23L, b.buffered)
        assertEquals(92L, b.nextPositionMs)
        assertEquals(0, b.dropBefore(0))
    }

    // ---- pré-carga ----

    @Test
    fun comecaSoComOsQuatroSegundos() {
        val g = PrebufferGate()
        assertEquals(4_000L, PREBUFFER_MS)
        assertEquals(GateDecision.Nothing, g.update(3_999, false))
        assertEquals(GateDecision.Start, g.update(4_000, false))
        assertTrue(g.playing)
        assertEquals(GateDecision.Nothing, g.update(4_000, false))
    }

    @Test
    fun faixaCurtaComecaQuandoOFluxoAcaba() {
        val g = PrebufferGate()
        assertEquals(GateDecision.Nothing, g.update(2_000, false))
        assertEquals(GateDecision.Start, g.update(2_000, true))
    }

    @Test
    fun fluxoVazioQueAcabouNaoComeca() {
        assertEquals(GateDecision.Nothing, PrebufferGate().update(0, true))
    }

    @Test
    fun paraQuandoAcabaOAudioEEnchePorDeNovo() {
        val g = PrebufferGate(); g.update(20_000, false)
        assertEquals(GateDecision.Nothing, g.update(400, false))
        assertEquals(GateDecision.Stall, g.update(399, false))
        assertFalse(g.playing)
        assertEquals(GateDecision.Nothing, g.update(3_999, false))
        assertEquals(GateDecision.Start, g.update(4_000, false))
    }

    @Test
    fun noFimDaFaixaNaoParaPorFaltaDeAudio() {
        val g = PrebufferGate(); g.update(20_000, false)
        assertEquals(GateDecision.Nothing, g.update(100, true))
    }

    @Test
    fun resetVoltaAEncher() {
        val g = PrebufferGate(); g.update(20_000, false); g.reset()
        assertFalse(g.playing)
        assertEquals(GateDecision.Start, g.update(4_000, false))
    }

    // ---- ritmo e retomada ----

    @Test
    fun anfitriaoNaoEncheAFilaNemAdiantaDemais() {
        assertTrue(canSendFrame(0, 1_000, 0))
        assertFalse(canSendFrame(MAX_QUEUE_BYTES, 1_000, 0)) // fila cheia
        assertTrue(canSendFrame(0, 19_999, 0))
        assertFalse(canSendFrame(0, 20_000, 0)) // 20 s à frente
        assertTrue(canSendFrame(0, 50_000, 31_000)) // a posição andou
    }

    @Test
    fun retomaNoQueTemOuPulaParaOAnfitriao() {
        assertEquals(60_000L, resumeTarget(60_500, 60_000)) // perto: continua do que tem
        assertEquals(70_000L, resumeTarget(70_000, null)) // nada guardado
        assertEquals(70_000L, resumeTarget(70_000, 40_000)) // ficou muito para trás
    }
}
