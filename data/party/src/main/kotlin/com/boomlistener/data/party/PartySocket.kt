// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import com.boomlistener.core.common.OfflineMode
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit

/** Um WebSocket aberto, escondido atrás de uma interface para testar sem rede. */
interface PartySocket {
    /** `false` se o socket já não aceita mais envio. */
    fun send(bytes: ByteArray): Boolean
    fun close()
}

interface PartySocketListener {
    fun onOpen()
    fun onMessage(bytes: ByteArray)
    fun onClosed()
}

fun interface PartySocketFactory {
    fun open(url: String, listener: PartySocketListener): PartySocket
}

/**
 * WebSocket de verdade (OkHttp). Com o modo offline ligado, falha antes de
 * abrir qualquer conexão. O ping do próprio WebSocket derruba conexões mortas.
 */
fun okHttpPartySocketFactory(): PartySocketFactory {
    val client = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .build()
    return PartySocketFactory { url, listener ->
        OfflineMode.requireOnline()
        val ws = client.newWebSocket(
            Request.Builder().url(url).header("Sec-WebSocket-Protocol", "mqtt").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) = listener.onOpen()
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) = listener.onMessage(bytes.toByteArray())
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = listener.onClosed()
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = listener.onClosed()
            },
        )
        object : PartySocket {
            override fun send(bytes: ByteArray) = ws.send(bytes.toByteString())
            override fun close() { ws.close(1000, null) }
        }
    }
}
