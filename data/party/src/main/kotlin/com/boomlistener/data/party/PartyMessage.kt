// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.json.JSONArray
import org.json.JSONObject

/** Uma música que alguém oferece à sala: só dados de catálogo, nunca o arquivo. */
data class CatalogEntry(
    val ownerId: String,
    /** Chave da música no aparelho de [ownerId] (não é um endereço de arquivo). */
    val trackKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
)

/** O que os celulares trocam pelo canal da sala. */
sealed interface PartyMessage {
    data class Hello(val id: String, val name: String) : PartyMessage
    data class Ping(val id: String, val sentAt: Long) : PartyMessage
    data class Pong(val id: String, val sentAt: Long, val remoteAt: Long) : PartyMessage

    /** "Esta faixa estava na posição P na hora T do anfitrião." */
    /** [stream] igual ao atual = "continue de onde parou"; diferente = fluxo de áudio novo (o convidado descarta o antigo). */
    data class Play(val ownerId: String, val trackKey: String, val positionMs: Long, val atHostMs: Long, val stream: Int = 0) : PartyMessage
    data class Pause(val positionMs: Long, val atHostMs: Long) : PartyMessage
    data class Seek(val positionMs: Long, val atHostMs: Long, val stream: Int = 0) : PartyMessage
    data class Catalog(val entries: List<CatalogEntry>) : PartyMessage
}

fun PartyMessage.toJson(): String = when (this) {
    is PartyMessage.Hello -> JSONObject().put("t", "hello").put("id", id).put("name", name)
    is PartyMessage.Ping -> JSONObject().put("t", "ping").put("id", id).put("s", sentAt)
    is PartyMessage.Pong -> JSONObject().put("t", "pong").put("id", id).put("s", sentAt).put("r", remoteAt)
    is PartyMessage.Play -> JSONObject().put("t", "play").put("o", ownerId).put("k", trackKey).put("p", positionMs).put("a", atHostMs).put("s", stream)
    is PartyMessage.Pause -> JSONObject().put("t", "pause").put("p", positionMs).put("a", atHostMs)
    is PartyMessage.Seek -> JSONObject().put("t", "seek").put("p", positionMs).put("a", atHostMs).put("s", stream)
    is PartyMessage.Catalog -> JSONObject().put("t", "catalog").put(
        "e",
        JSONArray().apply {
            entries.forEach {
                put(
                    JSONObject().put("o", it.ownerId).put("k", it.trackKey).put("ti", it.title)
                        .put("ar", it.artist).put("al", it.album).put("d", it.durationMs),
                )
            }
        },
    )
}.toString()

/** Lê uma mensagem; `null` para tipo desconhecido (versão mais nova) ou texto quebrado. */
fun parsePartyMessage(text: String): PartyMessage? = runCatching {
    val o = JSONObject(text)
    when (o.getString("t")) {
        "hello" -> PartyMessage.Hello(o.getString("id"), o.getString("name"))
        "ping" -> PartyMessage.Ping(o.getString("id"), o.getLong("s"))
        "pong" -> PartyMessage.Pong(o.getString("id"), o.getLong("s"), o.getLong("r"))
        "play" -> PartyMessage.Play(o.getString("o"), o.getString("k"), o.getLong("p"), o.getLong("a"), o.optInt("s", 0))
        "pause" -> PartyMessage.Pause(o.getLong("p"), o.getLong("a"))
        "seek" -> PartyMessage.Seek(o.getLong("p"), o.getLong("a"), o.optInt("s", 0))
        "catalog" -> PartyMessage.Catalog(
            o.getJSONArray("e").let { arr ->
                (0 until arr.length()).map {
                    val e = arr.getJSONObject(it)
                    CatalogEntry(e.getString("o"), e.getString("k"), e.getString("ti"), e.getString("ar"), e.getString("al"), e.getLong("d"))
                }
            },
        )
        else -> null
    }
}.getOrNull()
