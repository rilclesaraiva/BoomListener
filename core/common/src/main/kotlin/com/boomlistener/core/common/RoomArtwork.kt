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
    private const val MAX_ENTRIES = 400

    private val covers = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > MAX_ENTRIES
    }
    private val stamps = HashMap<String, Int>()
    private val _version = MutableStateFlow(0)

    /** Sobe a cada capa nova, para as telas lerem de novo. */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun uri(ownerId: String, trackKey: String) = "party:$ownerId:$trackKey"

    fun put(uri: String, bytes: ByteArray) {
        val next = _version.value + 1
        synchronized(covers) { covers[uri] = bytes; stamps[uri] = next }
        _version.value = next
    }

    fun get(uri: String): ByteArray? = synchronized(covers) { covers[uri] }

    /**
     * Carimbo desta capa: muda só quando a capa **desta** faixa chega (0 enquanto não chegou). Quem desenha usa isto na
     * chave da memória de capas; com o contador geral [version], cada capa que chegava (centenas num Mix) trocava a chave
     * de todas e a capa que toca era carregada de novo, piscando (registros de 25/12/2026).
     */
    fun stamp(uri: String): Int = synchronized(covers) { stamps[uri] ?: 0 }

    /** Quantas capas e quantos KB elas ocupam (só para o registro de memória, temporário). */
    fun usage(): Pair<Int, Int> = synchronized(covers) { covers.size to covers.values.sumOf { it.size } / 1024 }

    fun clear() {
        synchronized(covers) { covers.clear(); stamps.clear() }
        _version.value += 1
    }
}
