// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.app

import com.boomlistener.core.player.NowPlayingItem
import com.boomlistener.core.player.RoomItem
import com.boomlistener.core.player.RoomPlayback
import com.boomlistener.core.player.RoomPlayerState
import com.boomlistener.data.party.PartyEngine
import com.boomlistener.data.party.RoomState
import com.boomlistener.data.party.roomTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Mostra a sala da party no player do app (mini player, player cheio e
 * notificação de mídia). Na etapa 1 só o anfitrião controla; convidados veem.
 */
internal class PartyRoomPlayback(private val engine: PartyEngine, scope: CoroutineScope) : RoomPlayback {
    override val state: StateFlow<RoomPlayerState> = combine(
        engine.state, engine.nowPlaying, engine.queue, engine.catalog,
    ) { room, playing, queue, catalog ->
        val inRoom = room is RoomState.Hosting || room is RoomState.InRoom
        val items = roomTracks(playing, queue, catalog, engine.selfId).map { t ->
            // Faixa de outra pessoa: o endereço dela não vale neste aparelho (poderia cair noutra música daqui).
            val uri = if (t.own) t.trackKey else "party:${t.ownerId}:${t.trackKey}"
            RoomItem(NowPlayingItem(uri, t.title, t.artist, t.album), t.durationMs)
        }
        RoomPlayerState(
            active = inRoom,
            items = items,
            isPlaying = playing?.playing == true,
            canControl = room is RoomState.Hosting,
        )
    }.stateIn(scope, SharingStarted.Eagerly, RoomPlayerState())

    override fun positionMs(): Long = engine.positionMs()

    override fun setPlaying(playing: Boolean) { if (playing) engine.resume() else engine.pause() }

    override fun seekTo(positionMs: Long) = engine.seek(positionMs)

    override fun next() = engine.skip()

    override fun addOwn(uri: String) = engine.request(engine.selfId, uri)
}
