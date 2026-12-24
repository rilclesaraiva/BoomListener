// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import kotlin.math.abs

/**
 * Onde a faixa deveria estar agora. O anfitrião avisa "estava em
 * [anchorPositionMs] na hora [anchorHostTime]"; passado o tempo, a posição
 * esperada anda junto, se estiver tocando.
 */
fun expectedPositionMs(anchorPositionMs: Long, anchorHostTime: Long, hostNow: Long, playing: Boolean): Long =
    if (playing) anchorPositionMs + (hostNow - anchorHostTime).coerceAtLeast(0) else anchorPositionMs

/** O que fazer para alinhar com o anfitrião. */
sealed interface DriftAction {
    /** Dentro da folga: velocidade normal. */
    data object Keep : DriftAction

    /** Pequena diferença: ajusta a velocidade (1,0 ± 3 %). */
    data class Rate(val speed: Float) : DriftAction

    /** Diferença grande: pula direto para [positionMs]. */
    data class Seek(val positionMs: Long) : DriftAction
}

const val DRIFT_TOLERANCE_MS = 40L
const val DRIFT_SEEK_MS = 1_500L
const val DRIFT_MAX_RATE = 0.03f

/**
 * [driftMs] = minha posição − a esperada (positivo: estou adiantado).
 * Adiantado desacelera, atrasado acelera, até ±3 % (inaudível); acima de 1,5 s
 * o ajuste não adianta e a posição é refeita.
 */
fun correctDrift(driftMs: Long, expectedPositionMs: Long): DriftAction = when {
    abs(driftMs) <= DRIFT_TOLERANCE_MS -> DriftAction.Keep
    abs(driftMs) >= DRIFT_SEEK_MS -> DriftAction.Seek(expectedPositionMs)
    else -> DriftAction.Rate((1f - (driftMs / 5_000f)).coerceIn(1f - DRIFT_MAX_RATE, 1f + DRIFT_MAX_RATE))
}
