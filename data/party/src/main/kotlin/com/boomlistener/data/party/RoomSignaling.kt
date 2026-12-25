// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import java.security.SecureRandom
import javax.crypto.SecretKey

/** Brokers MQTT públicos por WebSocket seguro, os mesmos do laboratório. */
val DEFAULT_BROKERS = listOf(
    "wss://broker.emqx.io:8084/mqtt",
    "wss://broker.hivemq.com:8884/mqtt",
    "wss://test.mosquitto.org:8081",
)

/**
 * Ponto de encontro de uma sala: liga-se a todos os brokers ao mesmo tempo,
 * assina o tópico da sala e troca só mensagens de aperto de mão cifradas
 * (entrar, oferta, resposta). Cópias que chegam por mais de um broker e o eco
 * das próprias mensagens são descartados. Vale enquanto ao menos um broker
 * estiver de pé; não reconecta (a sala se forma em segundos, e os três brokers
 * dão folga).
 *
 * Os retornos de chamada vêm de threads do socket; quem usa deve lidar com isso.
 *
 * @param code os 6 símbolos já normalizados (sem hífen)
 * @param role "host" ou "guest"
 */
class RoomSignaling(
    private val code: String,
    private val role: String,
    private val brokers: List<String> = DEFAULT_BROKERS,
    private val sockets: PartySocketFactory,
    private val key: SecretKey = deriveRoomKey(code),
    private val random: SecureRandom = SecureRandom(),
    private val onMessage: (SignalMessage) -> Unit,
    /** (brokers prontos, total de brokers). */
    private val onStatus: (Int, Int) -> Unit = { _, _ -> },
) : SignalChannel {
    private val topic = roomTopic(code)
    private val filter = SignalFilter(role)
    private val lock = Any()
    private val links = mutableListOf<BrokerLink>()
    private var stopped = false

    private inner class BrokerLink(val url: String) : PartySocketListener {
        @Volatile var socket: PartySocket? = null
        var ready = false
        val parser = MqttParser()
        private var opened = false
        private var connectSent = false

        /** O WebSocket pode abrir antes de `socket` ser atribuído: o CONNECT sai quando as duas coisas já aconteceram. */
        private fun connectIfReady() {
            val target = synchronized(this) {
                if (connectSent || !opened || socket == null) return
                connectSent = true
                socket
            }
            target?.send(mqttConnect("bl-" + randomId(), keepAliveSeconds = 0))
        }

        fun attach(created: PartySocket?) {
            socket = created
            connectIfReady()
        }

        override fun onOpen() {
            synchronized(this) { opened = true }
            connectIfReady()
        }

        override fun onMessage(bytes: ByteArray) {
            val packets = try {
                parser.feed(bytes)
            } catch (e: MqttParser.ProtocolError) {
                socket?.close()
                markDown(this)
                return
            }
            for (packet in packets) when (packet) {
                is MqttPacket.ConnAck ->
                    if (packet.returnCode == 0) socket?.send(mqttSubscribe(1, topic)) else { socket?.close(); markDown(this) }
                is MqttPacket.SubAck -> markReady(this)
                is MqttPacket.Publish -> if (packet.topic == topic) receive(packet.payload)
                else -> Unit
            }
        }

        override fun onClosed() = markDown(this)
    }

    fun start() {
        com.boomlistener.core.common.DiagnosticLog.log("party", "signaling: start $role")
        val created = synchronized(lock) {
            if (stopped || links.isNotEmpty()) return
            brokers.map { BrokerLink(it) }.also { links += it }
        }
        onStatus(0, brokers.size)
        for (link in created) {
            // A fábrica pode falhar na hora (modo offline); esse broker só não entra.
            link.attach(try { sockets.open(link.url, link) } catch (e: Exception) { null })
        }
    }

    /** Publica uma mensagem em todos os brokers prontos. */
    override fun close() = stop()

    override fun send(type: String, guest: String, sdp: String?) {
        val message = SignalMessage(role, randomId(), type, guest, sdp)
        val payload = sealMessage(key, message.toJson(), random).toByteArray(Charsets.UTF_8)
        val packet = mqttPublish(topic, payload)
        val ready = synchronized(lock) { links.filter { it.ready } }
        for (link in ready) link.socket?.send(packet)
    }

    fun stop() {
        val toClose = synchronized(lock) {
            if (stopped) return
            stopped = true
            links.toList()
        }
        for (link in toClose) {
            link.socket?.send(mqttDisconnect())
            link.socket?.close()
        }
        onStatus(0, brokers.size)
    }

    /** Quantos brokers estão prontos agora. */
    val readyCount: Int get() = synchronized(lock) { links.count { it.ready } }

    private fun receive(payload: ByteArray) {
        val plain = openMessage(key, String(payload, Charsets.UTF_8)) ?: return
        val message = parseSignalMessage(plain) ?: return
        val accepted = synchronized(lock) { !stopped && filter.accept(message) }
        if (accepted) onMessage(message)
    }

    private fun markReady(link: BrokerLink) {
        val count = synchronized(lock) { link.ready = true; links.count { it.ready } }
        onStatus(count, brokers.size)
    }

    private fun markDown(link: BrokerLink) {
        val count = synchronized(lock) { if (!link.ready) return; link.ready = false; links.count { it.ready } }
        onStatus(count, brokers.size)
    }

    private fun randomId(): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        return String(CharArray(8) { alphabet[random.nextInt(alphabet.length)] })
    }
}
