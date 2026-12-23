// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualizerLevelsTest {
    private val low = Color(0xFF00FF00)
    private val mid = Color(0xFF00FFFF)
    private val high = Color(0xFF0000FF)

    private fun assertColor(expected: Color, actual: Color) {
        assertEquals(expected.red, actual.red, 0.02f)
        assertEquals(expected.green, actual.green, 0.02f)
        assertEquals(expected.blue, actual.blue, 0.02f)
    }

    @Test
    fun corNosExtremosENoMeio() {
        assertColor(low, barLevelColor(0f, low, mid, high))
        assertColor(mid, barLevelColor(0.5f, low, mid, high))
        assertColor(high, barLevelColor(1f, low, mid, high))
    }

    @Test
    fun forcaForaDeZeroAUmFicaNosExtremos() {
        assertColor(low, barLevelColor(-3f, low, mid, high))
        assertColor(high, barLevelColor(7f, low, mid, high))
    }

    /** Roda o ganho por [frames] quadros com o mesmo espectro e devolve o último resultado. */
    private fun settle(gain: BarsGain, bands: FloatArray, frames: Int = 600): FloatArray {
        val out = FloatArray(bands.size)
        repeat(frames) { gain.apply(bands, out) }
        return out
    }

    @Test
    fun musicaAltaNaoViraParedao() {
        // Todas as faixas entre 0,80 e 0,92: sem ganho ficariam todas quase cheias.
        val bands = FloatArray(24) { 0.80f + 0.12f * (it % 6) / 5f }
        val out = settle(BarsGain(), bands)
        assertTrue("maior ${out.max()}", out.max() > 0.9f)
        assertTrue("menor ${out.min()}", out.min() < 0.5f)
    }

    @Test
    fun musicaBaixaCresceSemEstourar() {
        val bands = FloatArray(24) { 0.10f + 0.20f * it / 23f }
        val out = settle(BarsGain(), bands)
        assertTrue(out.max() > bands.max() * 1.5f)
        assertTrue(out.max() <= 1f)
    }

    @Test
    fun silencioFicaEmZero() {
        val out = settle(BarsGain(), FloatArray(24), frames = 100)
        assertEquals(0f, out.max(), 0f)
    }

    @Test
    fun oFormatoDoEspectroSeMantem() {
        val bands = FloatArray(24) { 0.9f - 0.5f * it / 23f }
        val out = settle(BarsGain(), bands)
        for (i in 1 until out.size) assertTrue(out[i] <= out[i - 1] + 1e-4f)
    }
}
