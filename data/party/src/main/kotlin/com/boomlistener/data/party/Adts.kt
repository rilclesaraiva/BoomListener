// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

const val ADTS_HEADER_SIZE = 7
const val AAC_SAMPLES_PER_FRAME = 1024

private val SAMPLE_RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000)

/** Índice de taxa de amostragem do AAC, ou -1 se o AAC-LC não aceita a taxa. */
fun sampleRateIndex(rate: Int): Int = SAMPLE_RATES.indexOf(rate)

/** Duração de um quadro AAC de 1024 amostras, em ms (arredondada). */
fun aacFrameMs(rate: Int): Int = ((AAC_SAMPLES_PER_FRAME * 1000L + rate / 2) / rate).toInt()

/** Posição em ms do quadro de número [index], contada por amostras para não acumular erro de arredondamento. */
fun aacFramePositionMs(baseMs: Long, index: Int, rate: Int): Long = baseMs + index.toLong() * AAC_SAMPLES_PER_FRAME * 1000L / rate

/** Cabeçalho ADTS (MPEG-4, AAC-LC, sem CRC) para um quadro de [payloadSize] bytes. */
fun adtsHeader(payloadSize: Int, rate: Int, channels: Int): ByteArray {
    val idx = sampleRateIndex(rate)
    require(idx >= 0) { "taxa não suportada: $rate" }
    require(channels in 1..2) { "canais não suportados: $channels" }
    val len = payloadSize + ADTS_HEADER_SIZE
    return byteArrayOf(
        0xFF.toByte(),
        0xF1.toByte(),
        ((1 shl 6) or (idx shl 2) or (channels shr 2)).toByte(),
        (((channels and 3) shl 6) or ((len shr 11) and 3)).toByte(),
        ((len shr 3) and 0xFF).toByte(),
        (((len and 7) shl 5) or 0x1F).toByte(),
        0xFC.toByte(),
    )
}

data class AdtsInfo(val sampleRate: Int, val channels: Int, val frameLength: Int)

/** Lê o cabeçalho de um quadro; `null` se não for ADTS AAC-LC válido. */
fun parseAdts(frame: ByteArray): AdtsInfo? {
    if (frame.size <= ADTS_HEADER_SIZE) return null
    val b = IntArray(7) { frame[it].toInt() and 0xFF }
    if (b[0] != 0xFF || (b[1] and 0xF6) != 0xF0) return null
    val idx = (b[2] shr 2) and 0xF
    if (idx >= SAMPLE_RATES.size) return null
    val channels = ((b[2] and 1) shl 2) or (b[3] shr 6)
    if (channels !in 1..2) return null
    val len = ((b[3] and 3) shl 11) or (b[4] shl 3) or (b[5] shr 5)
    if (len != frame.size) return null
    return AdtsInfo(SAMPLE_RATES[idx], channels, len)
}

/** Configuração de 2 bytes que o decodificador do Android pede para AAC-LC (csd-0). */
fun audioSpecificConfig(rate: Int, channels: Int): ByteArray {
    val idx = sampleRateIndex(rate)
    require(idx >= 0)
    val v = (2 shl 11) or (idx shl 7) or (channels shl 3)
    return byteArrayOf((v shr 8).toByte(), v.toByte())
}
