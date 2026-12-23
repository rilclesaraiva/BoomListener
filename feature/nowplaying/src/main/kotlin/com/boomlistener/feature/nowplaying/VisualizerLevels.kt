// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Cor de uma barra pela força (0 a 1): [low] quando quase não há som, [mid] no
 * meio e [high] no mais forte. As três vêm do tema (nada de cor escrita na
 * mão), então o arco acompanha a cor dinâmica.
 */
internal fun barLevelColor(level: Float, low: Color, mid: Color, high: Color): Color {
    val v = level.coerceIn(0f, 1f)
    return if (v < 0.5f) lerp(low, mid, v * 2f) else lerp(mid, high, (v - 0.5f) * 2f)
}

/**
 * Ganho automático das barras: música masterizada alto vive perto do teto e
 * viraria uma "paredona" de barras iguais. Em vez de medir contra o máximo
 * possível, mede contra o que a própria música vem fazendo: o teto (a faixa
 * mais forte de agora) desce devagar e o piso (a mais fraca) sobe devagar, e
 * as barras são esticadas entre os dois. O formato do espectro se mantém.
 */
internal class BarsGain {
    private var ceiling = 0f
    private var floor = 1f

    /** Escreve em [out] as faixas de [bands] já ajustadas (0 a 1). */
    fun apply(bands: FloatArray, out: FloatArray) {
        var max = 0f
        var min = 1f
        for (b in bands) {
            if (b > max) max = b
            if (b < min) min = b
        }
        ceiling = maxOf(max, ceiling - CEILING_FALL)
        floor = minOf(min, floor + FLOOR_RISE)
        val base = floor * FLOOR_SHARE
        val range = maxOf(ceiling - base, MIN_RANGE)
        for (i in bands.indices) out[i] = ((bands[i] - base) / range).coerceIn(0f, 1f)
    }

    private companion object {
        /** Por quadro (≈ 16 ms): o teto desce ~0,06 por segundo. */
        const val CEILING_FALL = 0.001f

        /** Por quadro: o piso sobe ~0,03 por segundo. */
        const val FLOOR_RISE = 0.0005f

        /** Quanto do piso é descontado (o resto fica, para não zerar a faixa mais fraca). */
        const val FLOOR_SHARE = 0.7f

        /** Variação mínima medida: som quase parado não vira barra cheia. */
        const val MIN_RANGE = 0.25f
    }
}
