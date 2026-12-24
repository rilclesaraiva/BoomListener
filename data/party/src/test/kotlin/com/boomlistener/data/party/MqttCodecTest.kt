// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MqttCodecTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun connectTemOsBytesDoMqtt311() {
        val expected = bytes(0x10, 0x10, 0x00, 0x04, 'M'.code, 'Q'.code, 'T'.code, 'T'.code, 0x04, 0x02, 0x00, 0x1E, 0x00, 0x04, 'b'.code, 'l'.code, '-'.code, '1'.code)
        assertArrayEquals(expected, mqttConnect("bl-1"))
    }

    @Test
    fun subscribeComQosZero() {
        val expected = bytes(0x82, 0x08, 0x00, 0x01, 0x00, 0x03, 'a'.code, '/'.code, 'b'.code, 0x00)
        assertArrayEquals(expected, mqttSubscribe(1, "a/b"))
    }

    @Test
    fun pingEDisconnect() {
        assertArrayEquals(bytes(0xC0, 0x00), mqttPing())
        assertArrayEquals(bytes(0xE0, 0x00), mqttDisconnect())
    }

    @Test
    fun publishIdaEVolta() {
        val packet = mqttPublish("boomlistener/party/v1/x", "olá".toByteArray())
        val parsed = MqttParser().feed(packet)
        assertEquals(listOf<MqttPacket>(MqttPacket.Publish("boomlistener/party/v1/x", "olá".toByteArray())), parsed)
    }

    @Test
    fun tamanhoRestanteComMaisDeUmByte() {
        val payload = ByteArray(300) { (it % 251).toByte() } // exige 2 bytes de tamanho
        val packet = mqttPublish("t", payload)
        assertEquals(0x30, packet[0].toInt() and 0xFF)
        // tópico (2 + 1 bytes) + carga (300) = 303 = 0x12F: primeiro byte 0x2F com o bit de continuação (0xAF), depois 0x02
        assertEquals(0xAF, packet[1].toInt() and 0xFF)
        assertEquals(0x02, packet[2].toInt() and 0xFF)
        val parsed = MqttParser().feed(packet).single() as MqttPacket.Publish
        assertArrayEquals(payload, parsed.payload)
    }

    @Test
    fun pacoteChegandoEmPedacos() {
        val packet = mqttPublish("t", "abcdef".toByteArray())
        val parser = MqttParser()
        val out = mutableListOf<MqttPacket>()
        for (b in packet) out += parser.feed(byteArrayOf(b))
        assertEquals(listOf<MqttPacket>(MqttPacket.Publish("t", "abcdef".toByteArray())), out)
    }

    @Test
    fun doisPacotesNoMesmoQuadro() {
        val both = mqttPublish("t", "um".toByteArray()) + mqttPublish("t", "dois".toByteArray())
        assertEquals(2, MqttParser().feed(both).size)
    }

    @Test
    fun connackSubackPingResp() {
        val parser = MqttParser()
        assertEquals(listOf<MqttPacket>(MqttPacket.ConnAck(0)), parser.feed(bytes(0x20, 0x02, 0x00, 0x00)))
        assertEquals(listOf<MqttPacket>(MqttPacket.ConnAck(5)), parser.feed(bytes(0x20, 0x02, 0x00, 0x05)))
        assertEquals(listOf<MqttPacket>(MqttPacket.SubAck), parser.feed(bytes(0x90, 0x03, 0x00, 0x01, 0x00)))
        assertEquals(listOf<MqttPacket>(MqttPacket.PingResp), parser.feed(bytes(0xD0, 0x00)))
    }

    @Test
    fun publishComQosMaiorQueZeroPulaOIdDoPacote() {
        // 0x32 = PUBLISH qos 1; tópico "t", id 0x0007, carga "z"
        val packet = bytes(0x32, 0x06, 0x00, 0x01, 't'.code, 0x00, 0x07, 'z'.code)
        assertEquals(listOf<MqttPacket>(MqttPacket.Publish("t", "z".toByteArray())), MqttParser().feed(packet))
    }

    @Test
    fun pacoteQueOAppNaoUsaViraOther() {
        assertEquals(listOf<MqttPacket>(MqttPacket.Other(4)), MqttParser().feed(bytes(0x40, 0x02, 0x00, 0x01)))
    }

    @Test
    fun pacoteGrandeDemaisOuQuebradoDerrubaAConexao() {
        assertThrows(MqttParser.ProtocolError::class.java) { MqttParser(maxPacket = 10).feed(mqttPublish("t", ByteArray(50))) }
        assertThrows(MqttParser.ProtocolError::class.java) { MqttParser().feed(bytes(0x30, 0xFF, 0xFF, 0xFF, 0xFF, 0x01)) }
        assertThrows(MqttParser.ProtocolError::class.java) { MqttParser().feed(bytes(0x20, 0x01, 0x00)) }
    }
}
