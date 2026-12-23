// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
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
    fun gravesNoCentroEAgudosNasPontas() {
        val bands = 24
        // Ponta esquerda = faixa mais aguda; as duas barras do meio = faixa mais grave.
        assertEquals(bands - 1, mirrorBandIndex(0, bands))
        assertEquals(0, mirrorBandIndex(bands - 1, bands))
        assertEquals(0, mirrorBandIndex(bands, bands))
        assertEquals(bands - 1, mirrorBandIndex(2 * bands - 1, bands))
    }

    @Test
    fun oEspelhoEhSimetrico() {
        val bands = 24
        for (i in 0 until bands) {
            assertEquals(mirrorBandIndex(i, bands), mirrorBandIndex(2 * bands - 1 - i, bands))
        }
    }
}
