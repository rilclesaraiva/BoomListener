// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.common

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Capas das músicas de outras pessoas na sala de ouvir junto, guardadas na
 * memória (nada vai para o disco). A chave é o endereço `party:<dono>:<faixa>`
 * que o player usa para essas músicas; quem desenha a capa consulta aqui no
 * lugar do MediaStore. Guarda só as mais recentes.
 */
object RoomArtwork {
    private const val MAX_ENTRIES = 64

    private val covers = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > MAX_ENTRIES
    }
    private val _version = MutableStateFlow(0)

    /** Sobe a cada capa nova, para as telas lerem de novo. */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun uri(ownerId: String, trackKey: String) = "party:$ownerId:$trackKey"

    fun put(uri: String, bytes: ByteArray) {
        synchronized(covers) { covers[uri] = bytes }
        _version.value += 1
    }

    fun get(uri: String): ByteArray? = synchronized(covers) { covers[uri] }

    fun clear() {
        synchronized(covers) { covers.clear() }
        _version.value += 1
    }
}
