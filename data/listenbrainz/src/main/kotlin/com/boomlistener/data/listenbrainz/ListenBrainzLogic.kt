// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.listenbrainz

import org.json.JSONArray
import org.json.JSONObject

/** Uma música ouvida (30 s ou mais) para enviar ao ListenBrainz. */
data class Listen(
    val artist: String,
    val title: String,
    val album: String?,
    val timestampMs: Long,
)

/** Lotes pequenos: se um falhar, o resto da fila não se perde. */
internal const val BATCH_SIZE = 50

/** Fila guardada no aparelho enquanto não há internet (as mais antigas saem primeiro quando enche). */
internal const val MAX_PENDING = 500

/** O ListenBrainz exige artista e título; sem eles não há o que enviar. */
internal fun toListen(artist: String?, title: String, album: String?, timestampMs: Long): Listen? {
    val cleanArtist = artist?.trim().orEmpty()
    val cleanTitle = title.trim()
    if (cleanArtist.isEmpty() || cleanTitle.isEmpty() || cleanArtist.equals("<unknown>", ignoreCase = true)) return null
    return Listen(cleanArtist, cleanTitle, album?.trim()?.takeIf { it.isNotEmpty() && !it.equals("<unknown>", true) }, timestampMs)
}

/** Corpo do `POST /1/submit-listens`: "single" para uma, "import" para várias. */
internal fun buildPayload(listens: List<Listen>, appVersion: String): String {
    val payload = JSONArray()
    listens.forEach { listen ->
        val meta = JSONObject()
            .put("artist_name", listen.artist)
            .put("track_name", listen.title)
        listen.album?.let { meta.put("release_name", it) }
        meta.put(
            "additional_info",
            JSONObject()
                .put("media_player", "BoomListener")
                .put("submission_client", "BoomListener")
                .put("submission_client_version", appVersion),
        )
        payload.put(JSONObject().put("listened_at", listen.timestampMs / 1000).put("track_metadata", meta))
    }
    return JSONObject()
        .put("listen_type", if (listens.size == 1) "single" else "import")
        .put("payload", payload)
        .toString()
}

/** Põe [listen] no fim da fila e corta as mais antigas se passar de [MAX_PENDING]. */
internal fun enqueue(pending: List<Listen>, listen: Listen): List<Listen> = (pending + listen).takeLast(MAX_PENDING)

internal fun writePending(listens: List<Listen>): String {
    val array = JSONArray()
    listens.forEach {
        array.put(JSONObject().put("a", it.artist).put("t", it.title).put("l", it.album ?: JSONObject.NULL).put("ts", it.timestampMs))
    }
    return array.toString()
}

internal fun readPending(json: String): List<Listen> {
    val array = JSONArray(json)
    return (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        val artist = o.optString("a")
        val title = o.optString("t")
        if (artist.isEmpty() || title.isEmpty()) return@mapNotNull null
        Listen(artist, title, if (o.isNull("l")) null else o.optString("l").ifEmpty { null }, o.optLong("ts"))
    }
}

/** Um artista parecido (do ListenBrainz Labs). [score] maior = mais parecido. */
data class SimilarArtist(val mbid: String, val name: String, val score: Int)

/**
 * A resposta de `labs.api.listenbrainz.org/similar-artists/json` é uma lista de
 * `{artist_mbid, name, comment, type, gender, score, reference_mbid}`. Sai do mais para o menos parecido;
 * sem nome ou sem MBID, ignora; resposta que não é lista (erro) vira lista vazia.
 */
internal fun parseSimilarArtists(json: String, limit: Int = 30): List<SimilarArtist> {
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    return (0 until array.length())
        .mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name").trim()
            val mbid = o.optString("artist_mbid")
            if (name.isEmpty() || mbid.isEmpty()) null else SimilarArtist(mbid, name, o.optInt("score"))
        }
        .sortedByDescending { it.score }
        .take(limit)
}
