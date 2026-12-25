// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

/** O que uma conexão direta com outro celular avisa. Chamado de threads do WebRTC. */
interface PartyPeerEvents {
    fun onConnected()
    fun onMessage(data: ByteArray)
    /** A conexão acabou (falhou ou foi fechada). */
    fun onDisconnected()
}

/**
 * Uma conexão direta com outro celular (um canal de dados). Escondida atrás de
 * uma interface para as sessões serem testadas sem WebRTC de verdade.
 */
interface PartyPeer {
    /** Cria a oferta e espera os endereços serem descobertos; devolve o SDP completo. */
    suspend fun createOffer(): String

    /** Aceita a oferta e devolve a resposta (SDP completo). */
    suspend fun acceptOffer(offerSdp: String): String

    suspend fun acceptAnswer(answerSdp: String)

    /** `false` se o canal não está aberto. */
    fun send(data: ByteArray): Boolean

    /** Bytes ainda na fila de envio (para não encher a memória). */
    val bufferedBytes: Long

    fun close()
}

fun interface PartyPeerFactory {
    fun create(events: PartyPeerEvents): PartyPeer
}

/** Para o que as sessões precisam de um ponto de encontro. */
interface SignalChannel {
    fun send(type: String, guest: String, sdp: String? = null)

    /** Para de ouvir e de falar neste ponto de encontro (trocar de código ou fechar a sala). */
    fun close() {}
}
