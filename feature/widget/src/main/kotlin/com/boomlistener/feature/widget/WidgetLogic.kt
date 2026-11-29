// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import com.boomlistener.core.player.RepeatMode

/** Medidas da barra de progresso do widget, iguais às do `BoomSeekBar` do player (em dp). */
internal object BarDims {
    const val PLAYED_STROKE = 5f
    const val TRACK_STROKE = 4f
    const val THUMB_RADIUS = 10f
    const val GAP = 6f
    const val DOT_RADIUS = 2.5f
    const val HEIGHT = 22f
}

/** Onde cada pedaço da barra fica (em dp), já com o vão ao redor da bolinha. */
internal data class BarGeometry(
    val start: Float,
    val end: Float,
    val thumbX: Float,
    /** Fim da linha tocada; null se não sobra espaço para ela. */
    val playedEnd: Float?,
    /** Começo do trilho que falta; null se não sobra espaço. */
    val restStart: Float?,
    /** O pontinho do fim some aos poucos quando a bolinha chega perto. */
    val dotAlpha: Float,
)

internal fun barGeometry(widthDp: Float, fraction: Float): BarGeometry {
    val playedCap = BarDims.PLAYED_STROKE / 2
    val trackCap = BarDims.TRACK_STROKE / 2
    val start = playedCap
    val end = widthDp - trackCap
    val r = BarDims.THUMB_RADIUS
    val thumbX = (start + (end - start) * fraction.coerceIn(0f, 1f)).coerceIn(r, (widthDp - r).coerceAtLeast(r))
    // O traço redondo avança meia espessura além do ponto: o vão visível fica com GAP.
    val playedEnd = (thumbX - r - BarDims.GAP - playedCap).takeIf { it > start }
    val restStart = (thumbX + r + BarDims.GAP + trackCap).takeIf { it < end }
    val dotAlpha = ((end - (thumbX + r)) / (r * 2)).coerceIn(0f, 1f)
    return BarGeometry(start, end, thumbX, playedEnd, restStart, dotAlpha)
}

/** O que, quando muda, pede um desenho novo do widget (a posição fica de fora: tem o seu ritmo). */
internal data class RefreshKey(
    val uri: String?,
    val title: String?,
    val artist: String?,
    val isPlaying: Boolean,
    val shuffle: Boolean,
    val repeat: RepeatMode,
    val favorite: Boolean,
)

internal const val PROGRESS_REFRESH_MS = 5_000L

/** Muda algo do que se vê, ou, tocando, já passou tempo para a barra andar. */
internal fun shouldRefresh(previous: RefreshKey?, current: RefreshKey, lastRefreshMs: Long, nowMs: Long): Boolean =
    previous == null || previous != current || (current.isPlaying && nowMs - lastRefreshMs >= PROGRESS_REFRESH_MS)

internal fun progressFraction(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
