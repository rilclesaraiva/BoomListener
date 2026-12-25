// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import java.nio.ByteBuffer

/**
 * Pacotes de áudio pelo canal de dados. As mensagens de controle são JSON
 * (começam com `{`); os de áudio começam com um byte de tipo que nunca é `{`,
 * então o convidado distingue só olhando o primeiro byte.
 *
 * Cabeçalho (big-endian): tipo (1) · fluxo (4) · número do quadro (4) ·
 * posição do quadro na faixa em ms (4) · duração do quadro em ms (2) = 15 bytes,
 * seguidos do quadro AAC com cabeçalho ADTS.
 */
sealed interface AudioPacket {
    /** [stream] muda a cada "tocar" ou "pular": o que sobrou do fluxo antigo é descartado. */
    val stream: Int

    class Frame(
        override val stream: Int,
        val index: Int,
        val positionMs: Long,
        val durationMs: Int,
        val data: ByteArray,
    ) : AudioPacket

    /** A faixa acabou: não vêm mais quadros neste fluxo. */
    data class End(override val stream: Int, val totalFrames: Int) : AudioPacket
}

const val AUDIO_FRAME: Byte = 0x01
const val AUDIO_END: Byte = 0x02
const val AUDIO_HEADER_SIZE = 15

/** Tamanho máximo de um quadro aceito (AAC a 192 kbps tem ~600 bytes): protege contra lixo. */
const val AUDIO_MAX_FRAME = 8 * 1024

fun isAudioPacket(bytes: ByteArray): Boolean = bytes.isNotEmpty() && (bytes[0] == AUDIO_FRAME || bytes[0] == AUDIO_END)

fun AudioPacket.encode(): ByteArray = when (this) {
    is AudioPacket.Frame -> ByteBuffer.allocate(AUDIO_HEADER_SIZE + data.size)
        .put(AUDIO_FRAME).putInt(stream).putInt(index).putInt(positionMs.toInt()).putShort(durationMs.toShort())
        .put(data).array()
    is AudioPacket.End -> ByteBuffer.allocate(9).put(AUDIO_END).putInt(stream).putInt(totalFrames).array()
}

/** `null` para pacote quebrado, curto, grande demais ou de tipo desconhecido. */
fun decodeAudioPacket(bytes: ByteArray): AudioPacket? {
    if (bytes.isEmpty()) return null
    val b = ByteBuffer.wrap(bytes)
    return when (b.get()) {
        AUDIO_FRAME -> {
            if (bytes.size <= AUDIO_HEADER_SIZE || bytes.size - AUDIO_HEADER_SIZE > AUDIO_MAX_FRAME) return null
            val stream = b.getInt()
            val index = b.getInt()
            val position = b.getInt().toLong() and 0xFFFFFFFFL
            val duration = b.getShort().toInt() and 0xFFFF
            if (index < 0 || duration == 0) return null
            val data = ByteArray(bytes.size - AUDIO_HEADER_SIZE)
            b.get(data)
            AudioPacket.Frame(stream, index, position, duration, data)
        }
        AUDIO_END -> if (bytes.size != 9) null else AudioPacket.End(b.getInt(), b.getInt())
        else -> null
    }
}
