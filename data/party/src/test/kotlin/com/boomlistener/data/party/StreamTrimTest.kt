// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamTrimTest {
    @Test
    fun semPontoPedidoOuDepoisDeleNaoCorta() {
        assertEquals(0, pcmBytesBefore(5_000_000, 4_096, 0, 44_100, 2))
        assertEquals(0, pcmBytesBefore(5_000_000, 4_096, 5_000_000, 44_100, 2)) // começa exatamente no ponto
        assertEquals(0, pcmBytesBefore(6_000_000, 4_096, 5_000_000, 44_100, 2)) // já começa depois (o caso de antes: 4 s adiantado)
    }

    @Test
    fun blocoQueAtravessaOPontoCortaSoOQueSobra() {
        // 10 ms antes do ponto a 44,1 kHz estéreo = 441 quadros de 4 bytes
        assertEquals(441 * 4, pcmBytesBefore(1_000_000, 8_192, 1_010_000, 44_100, 2))
        // mono: 2 bytes por quadro
        assertEquals(441 * 2, pcmBytesBefore(1_000_000, 8_192, 1_010_000, 44_100, 1))
    }

    @Test
    fun blocoInteiroAntesDoPontoSomeTodo() {
        assertEquals(4_000, pcmBytesBefore(0, 4_000, 1_000_000, 44_100, 2)) // 1000 quadros = 22 ms, ponto a 1 s
        assertEquals(4_002, pcmBytesBefore(0, 4_002, 1_000_000, 44_100, 2)) // sobra de bytes não vira quadro: some junto
    }

    @Test
    fun dadosInvalidosNaoCortam() {
        assertEquals(0, pcmBytesBefore(0, 4_000, 1_000_000, 0, 2))
        assertEquals(0, pcmBytesBefore(0, 4_000, 1_000_000, 44_100, 0))
        assertEquals(0, pcmBytesBefore(0, 0, 1_000_000, 44_100, 2))
    }
}
