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
 * Força do som neste instante (0 a 1), de uma vez só: metade vem dos graves
 * (as 8 primeiras faixas, onde bate o bumbo) e metade da média de todas, com
 * o piso e o teto esticados para a barra mexer de verdade com a música.
 */
internal fun mirrorLevel(bands: FloatArray): Float {
    if (bands.isEmpty()) return 0f
    val bass = bands.take(8).average().toFloat()
    val all = bands.average().toFloat()
    val mix = 0.5f * bass + 0.5f * all
    return ((mix - 0.15f) / 0.6f).coerceIn(0f, 1f)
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
