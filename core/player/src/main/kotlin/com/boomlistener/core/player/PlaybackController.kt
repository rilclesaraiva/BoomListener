// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.player

import android.content.Context
import com.boomlistener.core.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Controle do player para as telas. A reprodução de verdade acontece no
 * [PlaybackService], que continua tocando com o app fechado; isto aqui é só o
 * "controle remoto" dele.
 */
/** Erros de "formato que este aparelho não toca". */
internal val UNSUPPORTED_FORMAT_ERRORS = setOf(
    androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
)

interface PlaybackController {
    val state: StateFlow<PlaybackState>

    /** Substitui a fila por [tracks] e começa a tocar a de posição [startIndex]. */
    fun play(tracks: List<Track>, startIndex: Int)

    /** Toca [tracks] em ordem aleatória (liga o aleatório). */
    fun playShuffled(tracks: List<Track>)

    fun togglePlayPause()

    /** Pula para a música da fila de posição original [index] e toca. */
    fun playQueueItem(index: Int)

    /**
     * Vai para a música da fila de posição original [index] como o botão de
     * próxima/anterior faria (deslizar a capa): não conta como "escolhida" e
     * mantém tocando ou pausado como estava.
     */
    fun skipToQueueItem(index: Int) = playQueueItem(index)

    /**
     * Mix: mantém o que já tocou e a música atual (sem interromper) e troca
     * tudo o que vem depois por [tracks], já na ordem em que devem tocar.
     */
    fun replaceUpNext(tracks: List<Track>) {}

    /**
     * "Adicionar à fila": [track] toca logo depois da música atual (é a
     * próxima). Sem nada tocando, começa a tocar ela.
     */
    fun playNext(track: Track) {}

    /**
     * Gesto "tocar a seguir" (deslizar a música para a direita): entra como a
     * próxima da fila; se já estava na fila, só sobe para a próxima, sem
     * duplicar. Pode ser desfeito por [undoQueueChange].
     */
    fun queueNext(track: Track) = playNext(track)

    /** Vai para o fim da fila (na sala, para quem não pode reordenar). Pode ser desfeito por [undoQueueChange]. */
    fun addToQueueEnd(track: Track) = playNext(track)

    /**
     * Desfaz a última mudança de fila pedida por gesto: [removeQueueItem],
     * [queueNext] ou [addToQueueEnd]. Sem nada a desfazer (ou se a música já
     * tocou ou saiu da sala), não faz nada.
     */
    fun undoQueueChange() {}

    /**
     * Título de cada música que não tocou porque o aparelho não tem como ler
     * o formato dela (o player já pulou para a próxima). Para avisar na tela.
     */
    val unsupported: Flow<String> get() = emptyFlow()

    /** Move a música da posição [from] para [to] (posições da lista original). */
    fun moveQueueItem(from: Int, to: Int)

    /** Tira da fila a música da posição [index] (da lista original). */
    fun removeQueueItem(index: Int)

    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun toggleShuffle()
    fun cycleRepeatMode()

    /** Para de tocar e esvazia a fila (some o mini player e a notificação). */
    fun stop()

    /**
     * As tags de [uri] foram editadas: atualiza título, artista e álbum na
     * fila (e na notificação) sem interromper a música.
     */
    fun updateTrackInfo(uri: String, title: String, artist: String?, album: String?) {}

    /**
     * A música [uri] foi apagada do aparelho: sai da fila (se era a que
     * tocava, passa para a próxima; se era a única, para tudo).
     */
    fun removeUri(uri: String) {
        val queue = state.value.queue
        val gone = queue.filter { it.item.uri == uri }
        if (gone.isEmpty()) return
        if (gone.size == queue.size) {
            stop()
            return
        }
        gone.map { it.index }.sortedDescending().forEach(::removeQueueItem)
    }
}

/**
 * Ponto de acesso provisório enquanto o app não tem Hilt: sempre a mesma
 * instância, conectada ao serviço de reprodução.
 */
object PlayerConnection {
    @Volatile
    private var instance: PlaybackController? = null

    fun controller(context: Context): PlaybackController =
        instance ?: synchronized(this) {
            instance ?: Media3PlaybackController(context.applicationContext).also { instance = it }
        }
}
