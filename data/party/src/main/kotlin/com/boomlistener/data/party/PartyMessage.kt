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

data class QueueItem(val ownerId: String, val trackKey: String)

/** Uma pessoa na sala, como o anfitrião a conhece ([id] é o mesmo que aparece como dono das músicas). */
data class RosterEntry(val id: String, val name: String)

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
    /** [replace] = primeira parte (apaga o que havia); as seguintes só acrescentam. Partes pequenas cabem no limite do canal de dados. */
    data class Catalog(val entries: List<CatalogEntry>, val replace: Boolean = true) : PartyMessage

    /** Alguém pede para tocar uma faixa (de qualquer dono presente) na fila da sala. */
    /** [position] >= 0: entra nessa posição da fila (0 = a próxima); -1: no fim. */
    data class Request(val ownerId: String, val trackKey: String, val position: Int = -1) : PartyMessage

    /** Anfitrião -> convidado: você foi removido da sala (não reconecte sozinho). */
    data object Kicked : PartyMessage

    /** Anfitrião -> todos: a fila acabou (ou ele parou); nada toca mais. Sem isto o convidado ficava com a última faixa "tocando". */
    data object Stop : PartyMessage

    /** Convidado -> anfitrião: o áudio do fluxo [stream] já tem o bastante guardado para começar. */
    data class Ready(val stream: Int) : PartyMessage

    /** Anfitrião -> todos: a faixa do fluxo [stream] está em [positionMs] na hora [atHostMs] do anfitrião (todos prontos, ou o tempo de espera acabou). */
    data class Start(val positionMs: Long, val atHostMs: Long, val stream: Int) : PartyMessage

    /** Um convidado pede ao anfitrião para pausar, retomar, mexer na barra ou pular ([positionMs] vale para [ControlAction.SEEK] (a posição) e [ControlAction.JUMP] (quantas músicas da fila pular, a escolhida inclusive)). */
    data class Control(val action: ControlAction, val positionMs: Long = 0L) : PartyMessage

    /** Um convidado pede ao anfitrião para mudar a ordem da fila: a música na posição [from] da fila (sem contar a que toca) vai para [to]. */
    data class MoveQueued(val from: Int, val to: Int) : PartyMessage

    /** O anfitrião avisa a votação para pular a faixa: [count] votos de [needed] precisos (0 = sem votação). */
    data class SkipVotes(val count: Int, val needed: Int) : PartyMessage

    /** O anfitrião avisa o que a sala deixa: [guestControl] = todos controlam (pausar, pular, barra e fila). */
    data class Settings(val guestControl: Boolean) : PartyMessage

    /** Um convidado pede ao anfitrião para remover da fila a música na posição [index] (sem contar a que toca). */
    data class RemoveQueued(val index: Int) : PartyMessage

    /** O anfitrião pede ao dono da faixa [trackKey] a capa dela (pequena, para o player de todos). */
    data class NeedCover(val trackKey: String) : PartyMessage

    /** Um convidado pede ao anfitrião as capas de faixas que está olhando em "Explorar bibliotecas" (dono e faixa de cada uma). */
    data class WantCovers(val items: List<QueueItem>) : PartyMessage

    /** A capa (JPEG pequeno) da faixa [trackKey] de [ownerId]; o dono manda ao anfitrião e o anfitrião repassa a todos. */
    class Cover(val ownerId: String, val trackKey: String, val data: ByteArray) : PartyMessage {
        override fun equals(other: Any?) = other is Cover && ownerId == other.ownerId && trackKey == other.trackKey && data.contentEquals(other.data)
        override fun hashCode() = 31 * (31 * ownerId.hashCode() + trackKey.hashCode()) + data.contentHashCode()
    }

    /**
     * A foto de perfil (JPEG pequeno) de [ownerId]. Cada pessoa manda a sua ao anfitrião (o dono vem da conexão, nunca do que ela escreve)
     * e o anfitrião repassa a todos e a quem entra depois. Sem foto, nada é enviado e a bolinha mostra a inicial.
     */
    class Photo(val ownerId: String, val data: ByteArray) : PartyMessage {
        override fun equals(other: Any?) = other is Photo && ownerId == other.ownerId && data.contentEquals(other.data)
        override fun hashCode() = 31 * ownerId.hashCode() + data.contentHashCode()
    }

    /** O anfitrião manda o dono da faixa transmiti-la desde [startMs] como fluxo [stream]. */
    data class Source(val trackKey: String, val startMs: Long, val stream: Int) : PartyMessage
    data object SourceStop : PartyMessage

    /** O anfitrião redefiniu o código da sala: quem já está dentro fica sabendo o novo (para convidar outros ou voltar depois de cair). */
    data class RoomCode(val code: String) : PartyMessage

    /** Quem está na sala (o anfitrião manda a cada mudança), para mostrar o nome do dono de cada música. */
    data class Roster(val people: List<RosterEntry>) : PartyMessage

    /** A fila da sala, na ordem. */
    data class Queue(val items: List<QueueItem>) : PartyMessage
}

fun PartyMessage.toJson(): String = when (this) {
    is PartyMessage.Hello -> JSONObject().put("t", "hello").put("id", id).put("name", name)
    is PartyMessage.Ping -> JSONObject().put("t", "ping").put("id", id).put("s", sentAt)
    is PartyMessage.Pong -> JSONObject().put("t", "pong").put("id", id).put("s", sentAt).put("r", remoteAt)
    is PartyMessage.Play -> JSONObject().put("t", "play").put("o", ownerId).put("k", trackKey).put("p", positionMs).put("a", atHostMs).put("s", stream)
    is PartyMessage.Pause -> JSONObject().put("t", "pause").put("p", positionMs).put("a", atHostMs)
    is PartyMessage.Seek -> JSONObject().put("t", "seek").put("p", positionMs).put("a", atHostMs).put("s", stream)
    is PartyMessage.Request -> JSONObject().put("t", "req").put("o", ownerId).put("k", trackKey).also { if (position >= 0) it.put("i", position) }
    PartyMessage.Kicked -> JSONObject().put("t", "kicked")
    PartyMessage.Stop -> JSONObject().put("t", "stop")
    is PartyMessage.Ready -> JSONObject().put("t", "ready").put("s", stream)
    is PartyMessage.Start -> JSONObject().put("t", "start").put("p", positionMs).put("a", atHostMs).put("s", stream)
    is PartyMessage.Control -> JSONObject().put("t", "ctl").put("a", action.name.lowercase()).put("p", positionMs)
    is PartyMessage.NeedCover -> JSONObject().put("t", "needcover").put("k", trackKey)
    is PartyMessage.WantCovers -> JSONObject().put("t", "wantcovers").put("q",
        JSONArray().apply { items.forEach { put(JSONObject().put("o", it.ownerId).put("k", it.trackKey)) } },
    )
    is PartyMessage.Cover -> JSONObject().put("t", "cover").put("o", ownerId).put("k", trackKey)
        .put("d", java.util.Base64.getEncoder().encodeToString(data))
    is PartyMessage.Photo -> JSONObject().put("t", "photo").put("o", ownerId)
        .put("d", java.util.Base64.getEncoder().encodeToString(data))
    is PartyMessage.MoveQueued -> JSONObject().put("t", "mv").put("f", from).put("o", to)
    is PartyMessage.SkipVotes -> JSONObject().put("t", "votes").put("n", count).put("m", needed)
    is PartyMessage.Settings -> JSONObject().put("t", "cfg").put("g", guestControl)
    is PartyMessage.RemoveQueued -> JSONObject().put("t", "rm").put("i", index)
    is PartyMessage.Source -> JSONObject().put("t", "src").put("k", trackKey).put("p", startMs).put("s", stream)
    PartyMessage.SourceStop -> JSONObject().put("t", "srcstop")
    is PartyMessage.RoomCode -> JSONObject().put("t", "code").put("c", code)
    is PartyMessage.Roster -> JSONObject().put("t", "roster").put(
        "p",
        JSONArray().apply { people.forEach { put(JSONObject().put("i", it.id).put("n", it.name)) } },
    )
    is PartyMessage.Queue -> JSONObject().put("t", "queue").put(
        "q",
        JSONArray().apply { items.forEach { put(JSONObject().put("o", it.ownerId).put("k", it.trackKey)) } },
    )
    is PartyMessage.Catalog -> JSONObject().put("t", "catalog").put("r", replace).put(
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
        "req" -> PartyMessage.Request(o.getString("o"), o.getString("k"), o.optInt("i", -1))
        "kicked" -> PartyMessage.Kicked
        "stop" -> PartyMessage.Stop
        "ready" -> PartyMessage.Ready(o.getInt("s"))
        "start" -> PartyMessage.Start(o.getLong("p"), o.getLong("a"), o.getInt("s"))
        "ctl" -> PartyMessage.Control(ControlAction.valueOf(o.getString("a").uppercase()), o.optLong("p", 0L))
        "photo" -> PartyMessage.Photo(o.optString("o", ""), java.util.Base64.getDecoder().decode(o.getString("d")))
        "needcover" -> PartyMessage.NeedCover(o.getString("k"))
        "wantcovers" -> PartyMessage.WantCovers(
            o.getJSONArray("q").let { arr -> (0 until arr.length()).map { QueueItem(arr.getJSONObject(it).getString("o"), arr.getJSONObject(it).getString("k")) } },
        )
        "cover" -> PartyMessage.Cover(o.optString("o", ""), o.getString("k"), java.util.Base64.getDecoder().decode(o.getString("d")))
        "mv" -> PartyMessage.MoveQueued(o.getInt("f"), o.getInt("o"))
        "votes" -> PartyMessage.SkipVotes(o.getInt("n"), o.getInt("m"))
        "cfg" -> PartyMessage.Settings(o.optBoolean("g", false))
        "rm" -> PartyMessage.RemoveQueued(o.getInt("i"))
        "src" -> PartyMessage.Source(o.getString("k"), o.getLong("p"), o.getInt("s"))
        "srcstop" -> PartyMessage.SourceStop
        "code" -> PartyMessage.RoomCode(o.getString("c"))
        "roster" -> PartyMessage.Roster(
            o.getJSONArray("p").let { arr -> (0 until arr.length()).map { RosterEntry(arr.getJSONObject(it).getString("i"), arr.getJSONObject(it).getString("n")) } },
        )
        "queue" -> PartyMessage.Queue(
            o.getJSONArray("q").let { arr -> (0 until arr.length()).map { QueueItem(arr.getJSONObject(it).getString("o"), arr.getJSONObject(it).getString("k")) } },
        )
        "catalog" -> PartyMessage.Catalog(
            o.getJSONArray("e").let { arr ->
                (0 until arr.length()).map {
                    val e = arr.getJSONObject(it)
                    CatalogEntry(e.getString("o"), e.getString("k"), e.getString("ti"), e.getString("ar"), e.getString("al"), e.getLong("d"))
                }
            },
            o.optBoolean("r", true),
        )
        else -> null
    }
}.getOrNull()

/** Entradas por parte: ~120 bytes cada, bem abaixo dos ~256 KB que o canal de dados aceita por mensagem. */
const val CATALOG_CHUNK = 300

/** Divide um catálogo em partes; a primeira apaga o que o outro lado tinha. Lista vazia vira uma parte vazia (limpa). */
fun chunkCatalog(entries: List<CatalogEntry>, size: Int = CATALOG_CHUNK): List<PartyMessage.Catalog> =
    if (entries.isEmpty()) listOf(PartyMessage.Catalog(emptyList(), true))
    else entries.chunked(size).mapIndexed { i, part -> PartyMessage.Catalog(part, replace = i == 0) }

/** Junta as partes que chegam. */
class CatalogStore(private val maxEntries: Int = 20_000) {
    private val items = mutableListOf<CatalogEntry>()
    val entries: List<CatalogEntry> get() = items.toList()

    fun apply(message: PartyMessage.Catalog) {
        if (message.replace) items.clear()
        for (e in message.entries) { if (items.size >= maxEntries) break; items += e }
    }
}
