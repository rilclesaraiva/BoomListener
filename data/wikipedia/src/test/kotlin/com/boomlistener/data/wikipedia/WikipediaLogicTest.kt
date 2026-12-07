// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.wikipedia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WikipediaLogicTest {
    @Test
    fun usaOIdiomaPedidoECaiParaOIngles() {
        val titles = mapOf("pt" to "Djavan", "en" to "Djavan (singer)")
        assertEquals("pt" to "Djavan", pickSitelink(titles, "pt"))
        assertEquals("en" to "Djavan (singer)", pickSitelink(mapOf("en" to "Djavan (singer)"), "pt"))
        assertEquals("pt" to "Djavan", pickSitelink(titles, "pt-BR"))
        assertNull(pickSitelink(mapOf("de" to "Djavan"), "pt"))
        assertNull(pickSitelink(emptyMap(), "en"))
    }

    @Test
    fun idiomaVazioVaiParaIngles() {
        assertEquals(listOf("en"), languagesToTry(""))
        assertEquals(listOf("es", "en"), languagesToTry("ES"))
    }

    @Test
    fun resumoCurtoJuntaOSegundoParagrafoETemTextoCompleto() {
        val intro = "Djavan é um cantor.\n\nNasceu em Maceió, em 1949.\n\nGravou muitos discos ao longo da carreira."
        val (summary, full) = splitIntro(intro)!!
        assertEquals("Djavan é um cantor.\n\nNasceu em Maceió, em 1949.\n\nGravou muitos discos ao longo da carreira.", summary)
        assertNull(full) // o resumo já é tudo
    }

    @Test
    fun resumoLongoFicaNoPrimeiroParagrafoEGuardaOResto() {
        val first = "A".repeat(300)
        val (summary, full) = splitIntro("$first\nSegundo parágrafo.")!!
        assertEquals(first, summary)
        assertEquals("$first\n\nSegundo parágrafo.", full)
    }

    @Test
    fun semTextoNaoHaBiografia() {
        assertNull(splitIntro(""))
        assertNull(splitIntro("  \n \n"))
    }
}
