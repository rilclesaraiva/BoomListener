// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.wikipedia

/** Os idiomas a procurar, na ordem: o pedido e, depois, o inglês. */
internal fun languagesToTry(language: String): List<String> {
    val wanted = language.trim().lowercase().take(2).ifBlank { "en" }
    return listOf(wanted, "en").distinct()
}

/**
 * O artigo a usar entre os da Wikidata ([titles]: idioma → título). Segue a ordem de [languagesToTry];
 * null se não há artigo em nenhum.
 */
internal fun pickSitelink(titles: Map<String, String>, language: String): Pair<String, String>? =
    languagesToTry(language).firstNotNullOfOrNull { lang ->
        titles[lang]?.takeIf { it.isNotBlank() }?.let { lang to it }
    }

/** Resumo: o primeiro parágrafo, mais o segundo se o primeiro for curto, sem passar de ~700 letras. */
private const val SHORT_PARAGRAPH = 220
private const val SUMMARY_LIMIT = 700

/**
 * Divide a introdução (texto simples, parágrafos separados por quebra de linha) em resumo e texto
 * completo. O texto completo é null quando o resumo já é tudo. null se não há texto.
 */
internal fun splitIntro(extract: String): Pair<String, String?>? {
    val paragraphs = extract.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (paragraphs.isEmpty()) return null
    val summary = StringBuilder(paragraphs.first())
    var used = 1
    while (used < paragraphs.size && summary.length < SHORT_PARAGRAPH && summary.length + paragraphs[used].length < SUMMARY_LIMIT) {
        summary.append("\n\n").append(paragraphs[used])
        used++
    }
    val full = paragraphs.joinToString("\n\n")
    return summary.toString() to full.takeIf { it.length > summary.length }
}
