// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

/**
 * A lista de músicas que a tela de cartas vai percorrer (vinda do Escaneamento) e o que ela gravou,
 * só na memória: a navegação não leva listas, e o escaneamento relê só as músicas gravadas ao voltar.
 */
object AutoCardsSession {
    private var songs: List<AuditSong> = emptyList()
    private val written = LinkedHashSet<String>()

    internal fun start(list: List<AuditSong>) {
        songs = list.distinctBy { it.uri }
        written.clear()
    }

    internal fun songs(): List<AuditSong> = songs

    internal fun markWritten(uris: Collection<String>) {
        written += uris
    }

    /** Entrega (e esquece) as músicas gravadas desde a última vez, para o escaneamento lê-las de novo. */
    internal fun drainWritten(): List<String> = written.toList().also { written.clear() }
}
