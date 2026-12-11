// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.listenbrainz

import android.content.Context
import kotlinx.coroutines.flow.StateFlow

/** Quem está ligado ao ListenBrainz (só o nome de usuário; o token fica no aparelho). */
data class ListenBrainzAccount(val userName: String)

sealed interface ConnectResult {
    data class Connected(val userName: String) : ConnectResult
    data object InvalidToken : ConnectResult
    data object NoConnection : ConnectResult
}

/**
 * Envio opcional do que a pessoa ouve ao ListenBrainz (MetaBrainz), com o token dela.
 * Desligado por padrão: sem token, nada sai do aparelho.
 */
interface ListenBrainzRepository {
    /** null = desligado. */
    val account: StateFlow<ListenBrainzAccount?>

    /** Só confere o [token] no ListenBrainz, sem guardar nada (o "Verificar" da tela). */
    suspend fun verify(token: String): ConnectResult

    /** Confere o [token] no ListenBrainz e, se valer, guarda e liga o envio. */
    suspend fun connect(token: String): ConnectResult

    /** Desliga e apaga o token e a fila de envios pendentes. */
    fun disconnect()

    /** Envia (ou guarda para depois, sem internet). Sem conta ligada, não faz nada. */
    suspend fun scrobble(artist: String?, title: String, album: String?, timestampMs: Long)

    /**
     * Artistas parecidos com o artista de MBID [artistMbid] (ListenBrainz Labs). Não precisa de conta nem
     * de token. Vazio se não há dado, sem internet ou no modo offline.
     */
    suspend fun similarArtists(artistMbid: String): List<SimilarArtist>
}

object ListenBrainzData {
    @Volatile
    private var instance: ListenBrainzRepository? = null

    fun repository(context: Context): ListenBrainzRepository =
        instance ?: synchronized(this) {
            instance ?: HttpListenBrainzRepository(context.applicationContext).also { instance = it }
        }
}
