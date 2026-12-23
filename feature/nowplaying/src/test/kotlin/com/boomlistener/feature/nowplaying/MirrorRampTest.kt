// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorRampTest {
    private val low = Color(0xFF00FF00)
    private val mid = Color(0xFF00FFFF)
    private val high = Color(0xFF0000FF)

    private fun assertColor(expected: Color, actual: Color) {
        assertEquals(expected.red, actual.red, 0.02f)
        assertEquals(expected.green, actual.green, 0.02f)
        assertEquals(expected.blue, actual.blue, 0.02f)
    }

    @Test
    fun extremosEMeio() {
        assertColor(low, mirrorBarColor(0f, low, mid, high))
        assertColor(mid, mirrorBarColor(0.5f, low, mid, high))
        assertColor(high, mirrorBarColor(1f, low, mid, high))
    }

    @Test
    fun forcaForaDeZeroAUmFicaNosExtremos() {
        assertColor(low, mirrorBarColor(-3f, low, mid, high))
        assertColor(high, mirrorBarColor(7f, low, mid, high))
    }

    @Test
    fun maisNovoNoCentroEMaisAntigoNasPontas() {
        val half = 24
        assertEquals(half - 1, mirrorDistance(0, half))
        assertEquals(0, mirrorDistance(half - 1, half))
        assertEquals(0, mirrorDistance(half, half))
        assertEquals(half - 1, mirrorDistance(2 * half - 1, half))
    }

    @Test
    fun oEspelhoEhSimetrico() {
        val half = 24
        for (i in 0 until half) {
            assertEquals(mirrorDistance(i, half), mirrorDistance(2 * half - 1 - i, half))
        }
    }

    @Test
    fun empurrarAndaParaForaEDescartaOMaisAntigo() {
        val history = floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f)
        pushMirror(history, 0.9f)
        assertEquals(listOf(0.9f, 0.1f, 0.2f, 0.3f), history.toList())
    }

    @Test
    fun umSomChegaAoBordaDepoisDeHalfPassos() {
        val half = 5
        val history = FloatArray(half)
        pushMirror(history, 1f)
        repeat(half - 1) { pushMirror(history, 0f) }
        assertEquals(1f, history[half - 1], 0f)
        pushMirror(history, 0f)
        assertEquals(0f, history.max(), 0f)
    }

    @Test
    fun forcaBrutaDoSom() {
        assertEquals(0f, mirrorMix(FloatArray(24)), 0f)
        assertEquals(1f, mirrorMix(FloatArray(24) { 1f }), 0f)
        assertEquals(0f, mirrorMix(FloatArray(0)), 0f)
        assertTrue(mirrorMix(FloatArray(24) { 0.7f }) > mirrorMix(FloatArray(24) { 0.4f }))
    }

    @Test
    fun gravesPesamMaisQueAgudos() {
        val bass = FloatArray(24) { if (it < 8) 0.9f else 0.1f }
        val treble = FloatArray(24) { if (it < 8) 0.1f else 0.9f }
        assertTrue(mirrorMix(bass) > mirrorMix(treble))
    }

    @Test
    fun musicaAltaNaoViraParedao() {
        // Som sempre perto do teto (0,70 a 0,80): sem ganho viraria tudo cheio.
        val gain = MirrorGain()
        var loud = 0f
        var quiet = 0f
        repeat(600) { step ->
            val hit = step % 2 == 0
            val level = gain.apply(if (hit) 0.8f else 0.7f)
            if (step >= 500) if (hit) loud = level else quiet = level
        }
        assertTrue("batida alta: $loud", loud > 0.8f)
        assertTrue("entre batidas baixa: $quiet", quiet < 0.3f)
    }

    @Test
    fun silencioFicaEmZero() {
        val gain = MirrorGain()
        repeat(100) { assertEquals(0f, gain.apply(0f), 0f) }
    }

    @Test
    fun musicaBaixaTambemMexe() {
        val gain = MirrorGain()
        var loud = 0f
        var quiet = 0f
        repeat(600) { step ->
            val hit = step % 2 == 0
            val level = gain.apply(if (hit) 0.35f else 0.25f)
            if (step >= 500) if (hit) loud = level else quiet = level
        }
        assertTrue(loud - quiet > 0.5f)
    }
}
