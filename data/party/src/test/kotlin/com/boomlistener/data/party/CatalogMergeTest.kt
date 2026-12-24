// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogMergeTest {
    private fun e(owner: String, key: String, title: String, artist: String, dur: Long = 200_000) =
        CatalogEntry(owner, key, title, artist, "", dur)

    @Test
    fun mesmaMusicaDeDoisDonosViraUmaComDoisDonos() {
        val merged = mergeCatalogs(
            listOf(e("a", "1", "Águas de Março", "Elis Regina"), e("b", "9", "Aguas de Marco", "ELIS REGINA", 201_500)),
        )
        assertEquals(1, merged.size)
        assertEquals(listOf("a", "b"), merged[0].owners.map { it.ownerId })
        assertEquals("Águas de Março", merged[0].title) // vale a primeira vista
    }

    @Test
    fun featEPontuacaoNaoSeparam() {
        val merged = mergeCatalogs(
            listOf(e("a", "1", "Crazy in Love (feat. Jay-Z)", "Beyoncé"), e("b", "2", "Crazy in Love", "Beyoncé")),
        )
        assertEquals(1, merged.size)
    }

    @Test
    fun softRockNaoViraSo() {
        assertEquals("soft rock", partyKey("Soft Rock"))
        assertEquals("song", partyKey("Song ft. Someone"))
        assertEquals("song", partyKey("Song [feat. Someone]"))
    }

    @Test
    fun duracaoMuitoDiferenteNaoJunta() {
        // Versão ao vivo / remix de outra duração
        val merged = mergeCatalogs(listOf(e("a", "1", "Song", "Band", 200_000), e("b", "2", "Song", "Band", 260_000)))
        assertEquals(2, merged.size)
    }

    @Test
    fun artistaDiferenteNaoJunta() {
        assertEquals(2, mergeCatalogs(listOf(e("a", "1", "Home", "Edith"), e("b", "2", "Home", "Phillip"))).size)
    }

    @Test
    fun mesmoDonoRepetidoNaoDuplica() {
        val one = e("a", "1", "Song", "Band")
        val merged = mergeCatalogs(listOf(one, one))
        assertEquals(1, merged.size)
        assertEquals(1, merged[0].owners.size)
    }

    @Test
    fun ordemSegueAPrimeiraAparicao() {
        val merged = mergeCatalogs(listOf(e("a", "1", "B", "x"), e("a", "2", "A", "x"), e("b", "3", "B", "x")))
        assertEquals(listOf("B", "A"), merged.map { it.title })
    }

    @Test
    fun disponibilidadeAcompanhaQuemEstaNaSala() {
        val t = mergeCatalogs(listOf(e("a", "1", "Song", "Band"), e("b", "2", "Song", "Band")))[0]
        assertTrue(isAvailable(t, setOf("a", "b")))
        assertEquals("a", pickOwner(t, setOf("a", "b"))?.ownerId)
        assertEquals("b", pickOwner(t, setOf("b"))?.ownerId)
        assertFalse(isAvailable(t, setOf("c")))
        assertNull(pickOwner(t, emptySet()))
    }
}
