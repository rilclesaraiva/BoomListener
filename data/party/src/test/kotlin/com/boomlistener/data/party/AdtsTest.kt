// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AdtsTest {
    private fun frame(payload: Int, rate: Int, ch: Int) = adtsHeader(payload, rate, ch) + ByteArray(payload)

    @Test
    fun cabecalhoVoltaIgual() {
        for ((rate, ch) in listOf(44100 to 2, 48000 to 2, 22050 to 1, 8000 to 1, 96000 to 2)) {
            val info = parseAdts(frame(371, rate, ch))!!
            assertEquals(rate, info.sampleRate); assertEquals(ch, info.channels); assertEquals(371 + 7, info.frameLength)
        }
    }

    @Test
    fun tamanhoGrandeUsaTodosOsBitsDoComprimento() {
        val info = parseAdts(frame(2000, 44100, 2))!!
        assertEquals(2007, info.frameLength)
    }

    @Test
    fun bytesConhecidosDe44100Estereo() {
        // 44100 Hz = índice 4, estéreo, quadro de 100 bytes no total (93 de dados)
        val h = adtsHeader(93, 44100, 2)
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x50, 0x80.toByte(), 0x0C, 0x9F.toByte(), 0xFC.toByte()), h)
    }

    @Test
    fun recusaLixoComprimentoErradoECanaisInvalidos() {
        assertNull(parseAdts(ByteArray(3)))
        assertNull(parseAdts(ByteArray(40)))
        val ok = frame(50, 44100, 2)
        assertNull(parseAdts(ok.copyOf(ok.size - 1))) // comprimento do cabeçalho não bate
        assertNull(parseAdts(ok.also { it[2] = (it[2].toInt() or 0x3C).toByte() })) // índice de taxa 15
        assertThrows(IllegalArgumentException::class.java) { adtsHeader(10, 44100, 6) }
        assertThrows(IllegalArgumentException::class.java) { adtsHeader(10, 12345, 2) }
    }

    @Test
    fun tempoDoQuadro() {
        assertEquals(23, aacFrameMs(44100)); assertEquals(21, aacFrameMs(48000))
        assertEquals(1_000_000L, aacFramePositionMs(1_000_000L, 0, 44100))
        // 43 quadros de 44,1 kHz = 44032 amostras ≈ 998 ms (sem somar 43 × 23)
        assertEquals(998L, aacFramePositionMs(0, 43, 44100))
    }

    @Test
    fun configuracaoDoDecodificador() {
        // AAC-LC (2), 44100 (4), estéreo (2): 00010 0100 0010 000 → 0x12 0x10
        assertArrayEquals(byteArrayOf(0x12, 0x10), audioSpecificConfig(44100, 2))
        // 48000 (3), mono: 00010 0011 0001 000 → 0x11 0x88
        assertArrayEquals(byteArrayOf(0x11, 0x88.toByte()), audioSpecificConfig(48000, 1))
    }
}
