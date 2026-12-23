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

/**
 * Posição de cada barra do espelho: as [bands] faixas (graves a agudos) viram
 * `2 * bands` barras, com os graves no centro e os agudos nas pontas.
 * Devolve, para a barra [index] (0 = ponta esquerda), o índice da faixa.
 */
internal fun mirrorBandIndex(index: Int, bands: Int): Int =
    if (index < bands) bands - 1 - index else index - bands
