// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

/** Uma música da sala (tocando ou na fila) já com os dados para mostrar. [own] = é da biblioteca desta pessoa. */
data class RoomTrack(
    val ownerId: String,
    val trackKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val own: Boolean,
)

/**
 * A música que toca agora seguida da fila, com título, artista e duração do
 * catálogo da sala. Faixa que não está mais no catálogo (dono saiu) fica de
 * fora da fila; se for a que toca, entra só com a chave, sem dados.
 */
fun roomTracks(
    nowPlaying: NowPlaying?,
    queue: List<QueueItem>,
    catalog: List<CatalogEntry>,
    selfId: String,
): List<RoomTrack> {
    fun find(owner: String, key: String) = catalog.firstOrNull { it.ownerId == owner && it.trackKey == key }
    fun make(owner: String, key: String, entry: CatalogEntry?) = RoomTrack(
        ownerId = owner,
        trackKey = key,
        title = entry?.title.orEmpty(),
        artist = entry?.artist.orEmpty(),
        album = entry?.album.orEmpty(),
        durationMs = entry?.durationMs ?: 0L,
        own = owner == selfId,
    )
    val result = mutableListOf<RoomTrack>()
    if (nowPlaying != null) result += make(nowPlaying.ownerId, nowPlaying.trackKey, find(nowPlaying.ownerId, nowPlaying.trackKey))
    queue.forEach { item -> find(item.ownerId, item.trackKey)?.let { result += make(item.ownerId, item.trackKey, it) } }
    return result
}
