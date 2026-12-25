// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

const val PREBUFFER_MS = 15_000L
const val STALL_BELOW_MS = 400L

/**
 * Fila de quadros do convidado: guarda o que chegou à frente do ponto de
 * reprodução, descarta quadros de fluxos antigos e repetidos, e diz quanto
 * áudio há guardado. Chamada de uma thread só (a que consome o canal).
 */
class StreamBuffer {
    private val frames = ArrayDeque<AudioPacket.Frame>()
    var stream: Int = -1
        private set
    var ended = false
        private set
    private var lastIndex = -1
    private var bufferedMs = 0L

    /** Novo fluxo (nova faixa ou pulo): esquece tudo do anterior. */
    fun startStream(id: Int) {
        frames.clear()
        stream = id
        ended = false
        lastIndex = -1
        bufferedMs = 0
    }

    /** `true` se o quadro entrou. Fluxo errado, repetido ou fora de ordem é ignorado. */
    fun add(frame: AudioPacket.Frame): Boolean {
        if (frame.stream != stream || ended || frame.index <= lastIndex) return false
        lastIndex = frame.index
        frames.addLast(frame)
        bufferedMs += frame.durationMs
        return true
    }

    fun end(packet: AudioPacket.End): Boolean {
        if (packet.stream != stream) return false
        ended = true
        return true
    }

    /** Tira o próximo quadro para tocar, ou `null` se acabou o que há. */
    fun poll(): AudioPacket.Frame? = frames.removeFirstOrNull()?.also { bufferedMs -= it.durationMs }

    /** Descarta os quadros que começam antes de [positionMs] (para alcançar o anfitrião). Devolve quantos. */
    fun dropBefore(positionMs: Long): Int {
        var n = 0
        while (frames.isNotEmpty() && frames.first().positionMs < positionMs) {
            bufferedMs -= frames.removeFirst().durationMs
            n++
        }
        return n
    }

    val buffered: Long get() = bufferedMs

    /** Posição do próximo quadro a tocar (ou `null` sem quadros). */
    val nextPositionMs: Long? get() = frames.firstOrNull()?.positionMs

    /** Tudo o que havia foi tocado e o fluxo terminou. */
    val finished: Boolean get() = ended && frames.isEmpty()
}

sealed interface GateDecision {
    data object Nothing : GateDecision
    data object Start : GateDecision
    data object Stall : GateDecision
}

/**
 * Decide quando tocar e quando parar para encher de novo. Começa com
 * [prebufferMs] guardados (ou o resto da faixa, se for mais curta); se o áudio
 * guardado cai abaixo de [stallBelowMs] no meio da faixa, para e enche de novo.
 */
class PrebufferGate(
    private val prebufferMs: Long = PREBUFFER_MS,
    private val stallBelowMs: Long = STALL_BELOW_MS,
) {
    var playing = false
        private set

    fun reset() { playing = false }

    fun update(bufferedMs: Long, streamEnded: Boolean): GateDecision {
        if (!playing) {
            if (bufferedMs >= prebufferMs || (streamEnded && bufferedMs > 0)) {
                playing = true
                return GateDecision.Start
            }
        } else if (!streamEnded && bufferedMs < stallBelowMs) {
            playing = false
            return GateDecision.Stall
        }
        return GateDecision.Nothing
    }
}
