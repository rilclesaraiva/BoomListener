// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

/** Fila de envio máxima por convidado (o laboratório travou no limite de ~257 KB). */
const val MAX_QUEUE_BYTES = 128L * 1024

/** Quanto adiantar ao convidado em relação ao que ele já deveria ter tocado. */
const val SEND_AHEAD_MS = 20_000L

/**
 * Ritmo do anfitrião: manda quadros enquanto o canal não está cheio e o
 * convidado ainda não tem [SEND_AHEAD_MS] além da posição atual. Assim a
 * pré-carga enche rápido, mas não se manda a faixa inteira de uma vez.
 */
fun canSendFrame(queuedBytes: Long, frameEndMs: Long, playheadMs: Long, maxQueue: Long = MAX_QUEUE_BYTES, aheadMs: Long = SEND_AHEAD_MS): Boolean =
    queuedBytes < maxQueue && frameEndMs - playheadMs < aheadMs

/** Quanto esperar quando [canSendFrame] diz não. */
const val SEND_WAIT_MS = 50L

/**
 * Convidado atrasado demais não se alcança sozinho: se o que ele tem guardado
 * ficou para trás da posição do anfitrião, pula para a posição esperada.
 */
fun resumeTarget(expectedHostPositionMs: Long, nextFramePositionMs: Long?): Long =
    if (nextFramePositionMs == null || nextFramePositionMs < expectedHostPositionMs - DRIFT_SEEK_MS) expectedHostPositionMs else nextFramePositionMs
