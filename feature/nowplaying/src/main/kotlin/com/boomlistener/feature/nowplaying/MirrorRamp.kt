// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Cor de uma barra do visualizador espelhado pela força (0 a 1): [low] quando
 * quase não há som, [mid] no meio e [high] no mais forte. As três vêm do tema
 * (nada de cor escrita na mão), então o arco acompanha a cor dinâmica.
 */
internal fun mirrorBarColor(level: Float, low: Color, mid: Color, high: Color): Color {
    val v = level.coerceIn(0f, 1f)
    return if (v < 0.5f) lerp(low, mid, v * 2f) else lerp(mid, high, (v - 0.5f) * 2f)
}

/** Barras de cada lado do centro. */
internal const val MIRROR_HALF = 24

/** Intervalo entre uma barra nova no centro e a seguinte (ns): ≈ 60 por segundo. */
internal const val MIRROR_STEP_NS = 16_000_000L

/**
 * Força bruta do som neste instante (0 a 1): metade vem dos graves (as 8
 * primeiras faixas, onde bate o bumbo) e metade da média de todas.
 */
internal fun mirrorMix(bands: FloatArray): Float {
    if (bands.isEmpty()) return 0f
    return (0.5f * bands.take(8).average().toFloat() + 0.5f * bands.average().toFloat()).coerceIn(0f, 1f)
}

/**
 * Ganho automático: música masterizada alto vive perto do teto e viraria uma
 * "paredona" de barras iguais. Em vez de medir contra o máximo possível, mede
 * contra o que a própria música vem fazendo (o teto desce devagar e o piso
 * sobe), então a batida aparece como subida em cima do volume de sempre.
 */
internal class MirrorGain {
    private var ceiling = 0f
    private var floor = 0f

    fun apply(mix: Float): Float {
        ceiling = maxOf(mix, ceiling - CEILING_FALL)
        floor = minOf(mix, floor + FLOOR_RISE)
        val range = maxOf(ceiling - floor, MIN_RANGE)
        return ((mix - floor) / range).coerceIn(0f, 1f)
    }

    private companion object {
        /** Por passo (≈ 16 ms): o teto desce ~0,06 por segundo. */
        const val CEILING_FALL = 0.001f

        /** Por passo: o piso sobe ~0,18 por segundo até alcançar o som. */
        const val FLOOR_RISE = 0.003f

        /** Variação mínima medida: som quase parado não vira barra cheia. */
        const val MIN_RANGE = 0.12f
    }
}

/**
 * Empurra [value] para o centro do histórico: o que estava no centro vai um
 * passo para fora, e o mais antigo sai pela borda. `history[0]` é o centro.
 */
internal fun pushMirror(history: FloatArray, value: Float) {
    for (k in history.size - 1 downTo 1) history[k] = history[k - 1]
    if (history.isNotEmpty()) history[0] = value
}

/**
 * Para a barra [index] (0 = ponta esquerda, `2 * half - 1` = ponta direita),
 * a distância ao centro, que é o índice dela no histórico: as duas do meio são
 * a mais nova (0) e as pontas, a mais antiga. Os dois lados ficam iguais.
 */
internal fun mirrorDistance(index: Int, half: Int): Int =
    if (index < half) half - 1 - index else index - half
