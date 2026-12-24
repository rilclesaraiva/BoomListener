// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import java.io.ByteArrayOutputStream

/*
 * O mínimo de MQTT 3.1.1 que o ponto de encontro usa (conectar, assinar um
 * tópico, publicar e receber sem confirmação, manter a conexão viva). Cada
 * pacote vai num quadro binário de WebSocket, como nos brokers públicos.
 */

sealed interface MqttPacket {
    data class ConnAck(val returnCode: Int) : MqttPacket
    data object SubAck : MqttPacket
    data class Publish(val topic: String, val payload: ByteArray) : MqttPacket {
        override fun equals(other: Any?) = other is Publish && other.topic == topic && other.payload.contentEquals(payload)
        override fun hashCode() = topic.hashCode() * 31 + payload.contentHashCode()
    }
    data object PingResp : MqttPacket
    /** Pacote válido que o app não usa. */
    data class Other(val type: Int) : MqttPacket
}

private fun ByteArrayOutputStream.writeString(text: String) {
    val bytes = text.toByteArray(Charsets.UTF_8)
    write(bytes.size shr 8); write(bytes.size and 0xFF); write(bytes)
}

private fun frame(firstByte: Int, body: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(firstByte)
    var n = body.size
    do {
        var digit = n % 128
        n /= 128
        if (n > 0) digit = digit or 0x80
        out.write(digit)
    } while (n > 0)
    out.write(body)
    return out.toByteArray()
}

fun mqttConnect(clientId: String, keepAliveSeconds: Int = 30): ByteArray {
    val body = ByteArrayOutputStream()
    body.writeString("MQTT")
    body.write(4) // nível 3.1.1
    body.write(0x02) // sessão limpa
    body.write(keepAliveSeconds shr 8); body.write(keepAliveSeconds and 0xFF)
    body.writeString(clientId)
    return frame(0x10, body.toByteArray())
}

fun mqttSubscribe(packetId: Int, topic: String): ByteArray {
    val body = ByteArrayOutputStream()
    body.write(packetId shr 8); body.write(packetId and 0xFF)
    body.writeString(topic)
    body.write(0) // qos 0
    return frame(0x82, body.toByteArray())
}

fun mqttPublish(topic: String, payload: ByteArray): ByteArray {
    val body = ByteArrayOutputStream()
    body.writeString(topic)
    body.write(payload)
    return frame(0x30, body.toByteArray())
}

fun mqttPing(): ByteArray = byteArrayOf(0xC0.toByte(), 0)

fun mqttDisconnect(): ByteArray = byteArrayOf(0xE0.toByte(), 0)

/**
 * Remonta pacotes a partir dos bytes que chegam (um quadro pode trazer mais de
 * um pacote ou só um pedaço). Pacote maior que [maxPacket] derruba a conexão
 * (erro), para um broker mal-intencionado não encher a memória.
 */
class MqttParser(private val maxPacket: Int = 256 * 1024) {
    private var buffer = ByteArray(0)

    class ProtocolError(message: String) : Exception(message)

    fun feed(bytes: ByteArray): List<MqttPacket> {
        buffer += bytes
        val out = mutableListOf<MqttPacket>()
        while (true) {
            if (buffer.size < 2) break
            var multiplier = 1
            var length = 0
            var i = 1
            var complete = false
            while (i < buffer.size && i <= 4) {
                val digit = buffer[i].toInt() and 0xFF
                length += (digit and 0x7F) * multiplier
                multiplier *= 128
                i++
                if (digit and 0x80 == 0) { complete = true; break }
            }
            if (!complete) {
                if (i > 4) throw ProtocolError("tamanho inválido")
                break
            }
            if (length > maxPacket) throw ProtocolError("pacote grande demais")
            if (buffer.size < i + length) break
            val first = buffer[0].toInt() and 0xFF
            val body = buffer.copyOfRange(i, i + length)
            buffer = buffer.copyOfRange(i + length, buffer.size)
            out += decode(first, body)
        }
        return out
    }

    private fun decode(first: Int, body: ByteArray): MqttPacket = when (first shr 4) {
        2 -> if (body.size >= 2) MqttPacket.ConnAck(body[1].toInt() and 0xFF) else throw ProtocolError("CONNACK curto")
        9 -> MqttPacket.SubAck
        13 -> MqttPacket.PingResp
        3 -> {
            if (body.size < 2) throw ProtocolError("PUBLISH curto")
            val topicLength = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
            if (body.size < 2 + topicLength) throw ProtocolError("PUBLISH quebrado")
            val topic = String(body, 2, topicLength, Charsets.UTF_8)
            val qos = (first shr 1) and 3
            val start = 2 + topicLength + if (qos > 0) 2 else 0 // com qos > 0 há um id de pacote
            if (start > body.size) throw ProtocolError("PUBLISH quebrado")
            MqttPacket.Publish(topic, body.copyOfRange(start, body.size))
        }
        else -> MqttPacket.Other(first shr 4)
    }
}
