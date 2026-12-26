// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.app

import com.boomlistener.core.player.NowPlayingItem
import com.boomlistener.core.player.RoomItem
import com.boomlistener.core.player.RoomPlayback
import com.boomlistener.core.player.RoomPlayerState
import com.boomlistener.data.party.ControlAction
import com.boomlistener.data.party.ControlDecision
import com.boomlistener.data.party.PartyEngine
import com.boomlistener.data.party.RoomState
import com.boomlistener.data.party.controlDecision
import com.boomlistener.data.party.roomTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn

/**
 * Mostra a sala da party no player do app (mini player, player cheio e
 * notificação de mídia). Quem controla segue `controlDecision`.
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
internal class PartyRoomPlayback(private val engine: PartyEngine, private val scope: CoroutineScope) : RoomPlayback {
    /** Posição pedida na barra, mostrada (parada, como "carregando") até o som chegar nela. */
    private val seeking = MutableStateFlow(false)
    @Volatile private var seekTarget = 0L
    private var seekJob: Job? = null

    // TEMPORÁRIO (sai antes de qualquer release): o que o player da sala recebeu, para achar por que título,
    // duração e fila podem chegar vazios no convidado.
    private var lastLog = ""

    override val state: StateFlow<RoomPlayerState> = combine(
        // A fila chega aos poucos (o Mix manda centenas de mudanças); o player só vê a fila quando ela sossega, senão
        // o carrossel do mini player era refeito a cada mudança e as capas piscavam.
        engine.state, engine.nowPlaying, engine.queue.debounce(QUEUE_SETTLE_MS), engine.catalog, engine.roster,
    ) { room, playing, queue, catalog, roster ->
        val reconnecting = room is RoomState.Reconnecting // a sala segue no player enquanto o app tenta voltar
        val inRoom = room is RoomState.Hosting || room is RoomState.InRoom
        if (inRoom || reconnecting) {
            fun known(owner: String, key: String) = catalog.any { it.ownerId == owner && it.trackKey == key }
            val line = "player: tocando=${playing?.ownerId}:${playing?.trackKey?.takeLast(24)} achou=${playing?.let { known(it.ownerId, it.trackKey) }} " +
                "catalogo=${catalog.size} donos=${catalog.map { it.ownerId }.distinct()} fila=${queue.size} " +
                "filaAchadas=${queue.count { known(it.ownerId, it.trackKey) }} eu=${engine.selfId} " +
                // TEMPORÁRIO (sai antes de qualquer release): quem sou eu na sala e de quem são as músicas da fila (quem fez o Mix).
                "papel=${if (room is RoomState.Hosting) "ANFITRIÃO" else "CONVIDADO"} filaPorDono=${queue.groupingBy { it.ownerId }.eachCount()}"
            if (line != lastLog) { lastLog = line; com.boomlistener.core.common.DiagnosticLog.log("party", line) }
        }
        val items = roomTracks(playing, queue, catalog, engine.selfId).map { t ->
            // Faixa de outra pessoa: o endereço dela não vale neste aparelho (poderia cair noutra música daqui).
            val uri = if (t.own) t.trackKey else "party:${t.ownerId}:${t.trackKey}"
            RoomItem(NowPlayingItem(uri, t.title, t.artist, t.album, owner = roster[t.ownerId]?.takeIf { it.isNotBlank() }), t.durationMs)
        }
        RoomPlayerState(
            active = inRoom || reconnecting,
            items = items,
            isPlaying = playing?.playing == true && !reconnecting,
            // 2 pessoas: qualquer uma controla; 3+: pausar/barra só o anfitrião e pular é por votação (ver controlDecision)
            canControl = room is RoomState.Hosting || (inRoom && controlDecision(ControlAction.PAUSE, roster.size) == ControlDecision.Do),
            canSkip = inRoom,
            canPauseLocally = room is RoomState.InRoom,
        )
    }.combine(engine.localPaused) { room, localPaused -> room.copy(isPlaying = room.isPlaying && !localPaused) }
        // Com o interruptor do anfitrião, todos controlam; o convidado também mexe na barra e pausa para todos.
        .combine(engine.guestControl) { room, everyone -> if (room.active && everyone) room.copy(canControl = true) else room }
        // Som ainda carregando (ou esperando os outros): a barra não corre à toa.
        .combine(engine.waiting) { room, waiting -> if (room.active && waiting && room.items.isNotEmpty()) room.copy(buffering = true) else room }
        .combine(seeking) { room, pending -> if (pending && room.items.isNotEmpty()) room.copy(buffering = true) else room }
        // Votação para pular: aparece no player (o "1/2" da música que toca).
        .combine(engine.skipVotes) { room, votes ->
            if (votes.count > 0 && room.items.isNotEmpty()) {
                room.copy(
                    skipVotes = votes.count, skipNeeded = votes.needed,
                    items = room.items.mapIndexed { i, it -> if (i == 0) it.copy(item = it.item.copy(skipVotes = "${votes.count}/${votes.needed}")) else it },
                )
            } else room
        }
        // Capas de outras pessoas chegam depois da música: entram na notificação quando chegam.
        .combine(com.boomlistener.core.common.RoomArtwork.version) { st, _ ->
            st.copy(items = st.items.map { item ->
                if (item.item.uri.startsWith("party:")) item.copy(artwork = com.boomlistener.core.common.RoomArtwork.get(item.item.uri)) else item
            })
        }
        .stateIn(scope, SharingStarted.Eagerly, RoomPlayerState())

    override fun positionMs(): Long = if (seeking.value) seekTarget else engine.positionMs()

    override fun setPlaying(playing: Boolean) = engine.setPlaying(playing)

    override fun seekTo(positionMs: Long) {
        seekTarget = positionMs
        seeking.value = true
        engine.seek(positionMs)
        // Solta quando o som já está perto do ponto pedido e nada carrega; no máximo SEEK_WAIT_MS (pedido recusado).
        seekJob?.cancel()
        seekJob = scope.launch {
            val limit = System.nanoTime() + SEEK_WAIT_MS * 1_000_000
            delay(SEEK_MIN_MS)
            while (System.nanoTime() < limit && !(kotlin.math.abs(engine.positionMs() - positionMs) < SEEK_CLOSE_MS && !engine.waiting.value)) delay(100)
            seeking.value = false
        }
    }

    override fun next() = engine.skip()

    override fun skipTo(count: Int) = engine.jumpTo(count)

    override fun moveQueued(from: Int, to: Int) = engine.moveQueued(from, to)

    override fun removeQueued(index: Int) = engine.removeQueued(index)

    override fun addOwn(uri: String) = engine.request(engine.selfId, uri)
}

private const val QUEUE_SETTLE_MS = 150L
private const val SEEK_WAIT_MS = 6_000L
private const val SEEK_MIN_MS = 300L
private const val SEEK_CLOSE_MS = 3_000L
