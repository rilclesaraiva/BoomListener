// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Chave, nos extras do item do Media3, do nome de quem tem a música na sala. */
internal const val ROOM_OWNER_KEY = "room_owner"

/** Idem, dos votos para pular ("1/2") da música que toca. */
internal const val ROOM_VOTES_KEY = "room_votes"

/** Uma música da sala vista pelo player. [durationMs] 0 = não se sabe. */
data class RoomItem(val item: NowPlayingItem, val durationMs: Long, val artwork: ByteArray? = null)

/** Uma pessoa da sala. [photo] é a foto de perfil (JPEG) quando ela já chegou; sem foto, a bolinha mostra a inicial. */
class RoomPerson(val id: String, val name: String, val isSelf: Boolean, val isHost: Boolean, val photo: ByteArray? = null)

/** Uma música da biblioteca de alguém da sala; [uri] é o mesmo endereço que o item da fila usa (serve para saber se já está nela). */
data class RoomCatalogEntry(val ownerId: String, val uri: String, val title: String, val artist: String, val album: String)

/**
 * A sala de "ouvir junto" como o player a enxerga: a música que toca agora
 * (primeira de [items]) e as próximas. [active] falso = sem sala, o player
 * normal manda.
 */
data class RoomPlayerState(
    val active: Boolean = false,
    val items: List<RoomItem> = emptyList(),
    val isPlaying: Boolean = false,
    /** Pausar, retomar e mexer na barra por este aparelho. */
    val canControl: Boolean = false,
    /** Pedir para pular (o anfitrião pula; convidado pede, e com 3+ pessoas a sala vota). */
    val canSkip: Boolean = false,
    /** Pausar e retomar só para este aparelho (convidado que não pausa a sala toda); a barra e o resto seguem travados. */
    val canPauseLocally: Boolean = false,
    /** Votação para pular a música que toca: [skipVotes] de [skipNeeded] (0 = não há). */
    /** O som ainda está carregando ou esperando os outros: o player mostra "carregando" e a barra espera. */
    val buffering: Boolean = false,
    val skipVotes: Int = 0,
    val skipNeeded: Int = 0,
    /** Quem está na sala agora (a própria pessoa inclusa). */
    val people: List<RoomPerson> = emptyList(),
    /** As músicas de todas as bibliotecas da sala (para "Explorar bibliotecas"). */
    val catalog: List<RoomCatalogEntry> = emptyList(),
    /** As que mais de uma pessoa tem (uma cópia de cada), das mais compartilhadas para as menos. */
    val common: List<RoomCatalogEntry> = emptyList(),
)

/**
 * O que o player precisa de uma sala para mostrá-la no mini player, no player
 * cheio e na notificação de mídia. Quem implementa (a feature da party) fica
 * fora do `core`, e o `:app` liga uma na outra em [RoomPlaybackHooks].
 */
interface RoomPlayback {
    val state: StateFlow<RoomPlayerState>

    /** Onde a música da sala está agora (anda sozinha enquanto toca). */
    fun positionMs(): Long

    fun setPlaying(playing: Boolean)

    /**
     * Pausa ou retoma só neste aparelho, sem mexer na sala (nem quando [setPlaying] pausaria todos): é o que o foco
     * de áudio do Android usa (ligação, outro app tocando). Sem isto, a chamada pausava a música de todo mundo.
     */
    fun setLocalPaused(paused: Boolean) = setPlaying(!paused)

    fun seekTo(positionMs: Long)

    /** Passa para a próxima da fila da sala. */
    fun next()

    /**
     * Toca a música [count] posições à frente na fila (1 = a próxima), de uma vez. As do meio saem da fila sem
     * tocar. Sem isto, tocar uma música distante virava [count] pulos seguidos.
     */
    fun skipTo(count: Int) { repeat(count) { next() } }

    /** Muda a ordem da fila: a música na posição [from] da fila (sem contar a que toca) vai para [to]. */
    fun moveQueued(from: Int, to: Int)

    /** Remove da fila a música na posição [index] (sem contar a que toca). */
    fun removeQueued(index: Int)

    /** Pede à fila da sala uma música desta biblioteca (pelo endereço dela). */
    fun addOwn(uri: String)

    /** Pede as capas das músicas [uris] (endereços `party:<dono>:<faixa>`) que estão aparecendo em "Explorar bibliotecas". */
    fun requestCovers(uris: List<String>) {}

    /** Igual a [addOwn], mas entra na posição [position] da fila (0 = a próxima). Quem não pode reordenar cai no fim. */
    fun addOwnAt(uri: String, position: Int) = addOwn(uri)
}

/** Ponto de ligação entre o serviço de reprodução e a sala (o `:app` preenche). */
object RoomPlaybackHooks {
    val source = MutableStateFlow<RoomPlayback?>(null)
}
