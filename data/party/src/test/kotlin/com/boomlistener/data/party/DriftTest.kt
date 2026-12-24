// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriftTest {
    @Test
    fun posicaoEsperadaAndaComOTempoSoTocando() {
        assertEquals(12_500, expectedPositionMs(10_000, 100_000, 102_500, playing = true))
        assertEquals(10_000, expectedPositionMs(10_000, 100_000, 102_500, playing = false))
        assertEquals(10_000, expectedPositionMs(10_000, 100_000, 99_000, playing = true)) // relógio recuou
    }

    @Test
    fun dentroDaFolgaMantem() {
        assertEquals(DriftAction.Keep, correctDrift(0, 5_000))
        assertEquals(DriftAction.Keep, correctDrift(40, 5_000))
        assertEquals(DriftAction.Keep, correctDrift(-40, 5_000))
    }

    @Test
    fun adiantadoDesacelera() {
        val a = correctDrift(500, 5_000) as DriftAction.Rate
        assertTrue(a.speed < 1f)
    }

    @Test
    fun atrasadoAcelera() {
        val a = correctDrift(-500, 5_000) as DriftAction.Rate
        assertTrue(a.speed > 1f)
    }

    @Test
    fun velocidadeNuncaPassaDeTresPorCento() {
        val a = correctDrift(1_499, 5_000) as DriftAction.Rate
        assertEquals(1f - DRIFT_MAX_RATE, a.speed, 1e-6f)
        val b = correctDrift(-1_499, 5_000) as DriftAction.Rate
        assertEquals(1f + DRIFT_MAX_RATE, b.speed, 1e-6f)
    }

    @Test
    fun diferencaGrandePula() {
        assertEquals(DriftAction.Seek(7_000), correctDrift(1_500, 7_000))
        assertEquals(DriftAction.Seek(7_000), correctDrift(-20_000, 7_000))
    }
}
