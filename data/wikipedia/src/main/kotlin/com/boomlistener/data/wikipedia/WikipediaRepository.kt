// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.wikipedia

import android.content.Context

/** A biografia de um artista, tirada da introdução do artigo da Wikipédia. */
data class ArtistBio(
    /** O começo do texto (um ou dois parágrafos). */
    val summary: String,
    /** A introdução inteira, quando há mais que o resumo. */
    val content: String?,
    /** Endereço do artigo (crédito e "ler no site"). */
    val url: String,
    /** Idioma do artigo ("pt", "en"…): pode ser o inglês quando não há no idioma pedido. */
    val language: String,
)

sealed interface BioResult {
    data class Found(val bio: ArtistBio) : BioResult
    data object NotFound : BioResult
    data object Failed : BioResult
}

/**
 * Biografias da Wikipédia. O artigo certo vem do item da Wikidata do artista (que o MusicBrainz
 * guarda), nunca de uma busca pelo nome, para não confundir homônimos. Só informação; nada é tocado.
 */
interface WikipediaRepository {
    /** A biografia no idioma [language] ("pt", "en"…), caindo para o inglês se não houver artigo. */
    suspend fun artistBio(wikidataId: String, language: String): BioResult
}

/** Ponto de acesso provisório enquanto o app não tem Hilt. */
object WikipediaData {
    @Volatile
    private var instance: WikipediaRepository? = null

    fun repository(context: Context): WikipediaRepository =
        instance ?: synchronized(this) {
            instance ?: HttpWikipediaRepository(context.applicationContext).also { instance = it }
        }
}
