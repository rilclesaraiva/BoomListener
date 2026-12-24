// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

/**
 * Uma medida de ida e volta (estilo NTP): [sentAt] é a hora local do envio,
 * [remoteAt] a hora do outro celular ao responder e [receivedAt] a hora local
 * da volta (todas em ms).
 */
data class ClockSample(val sentAt: Long, val remoteAt: Long, val receivedAt: Long) {
    val roundTrip: Long get() = receivedAt - sentAt

    /** Quanto o relógio do outro está à frente do meu (ms), supondo ida e volta iguais. */
    val offset: Long get() = remoteAt - (sentAt + receivedAt) / 2
}

/**
 * Diferença entre o meu relógio e o do anfitrião. Guarda as últimas medidas e
 * confia na de menor ida e volta (a menos afetada por atraso de rede).
 */
class ClockSync(private val keep: Int = 8) {
    private val samples = ArrayDeque<ClockSample>()

    val hasEstimate: Boolean get() = samples.isNotEmpty()

    fun add(sample: ClockSample) {
        if (sample.roundTrip < 0) return // relógio andou para trás: descarta
        samples.addLast(sample)
        while (samples.size > keep) samples.removeFirst()
    }

    private val best: ClockSample? get() = samples.minByOrNull { it.roundTrip }

    /** Ida e volta da melhor medida (ms), ou `null` sem medidas. */
    val roundTripMs: Long? get() = best?.roundTrip

    /** Hora do anfitrião que corresponde à hora local [localNow]. */
    fun hostTime(localNow: Long): Long = localNow + (best?.offset ?: 0L)

    /** Hora local que corresponde a uma hora do anfitrião. */
    fun localTime(hostTime: Long): Long = hostTime - (best?.offset ?: 0L)
}
