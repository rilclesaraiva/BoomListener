// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomCommonTest {
    private fun e(owner: String, title: String, artist: String, key: String = "$owner/$title") =
        CatalogEntry(owner, key, title, artist, "", 1000)

    @Test
    fun achaMusicaDeDuasPessoasComAcentoMaiusculaEFeat() {
        val common = commonTracks(
            listOf(
                e("ana", "Coração Selvagem", "Zé Ramalho"),
                e("bia", "CORACAO SELVAGEM (feat. Convidado)", "ze ramalho"),
                e("bia", "Outra", "Alguém"),
            ),
            selfId = "ana",
        )
        assertEquals(1, common.size)
        assertEquals(listOf("ana", "bia"), common.single().owners)
        assertEquals("ana", common.single().pick.ownerId) // a cópia de quem pergunta
    }

    @Test
    fun homonimosDeArtistasDiferentesNaoCasam() {
        val common = commonTracks(listOf(e("ana", "Home", "Daughter"), e("bia", "Home", "Depeche Mode")), "ana")
        assertTrue(common.isEmpty())
    }

    @Test
    fun mesmaPessoaComDuasCopiasNaoContaComoEmComum() {
        val common = commonTracks(listOf(e("ana", "Roxanne", "The Police", "k1"), e("ana", "Roxanne", "The Police", "k2")), "ana")
        assertTrue(common.isEmpty())
    }

    @Test
    fun maisCompartilhadasVemPrimeiroEEscolheOutroSeEuNaoTenho() {
        val common = commonTracks(
            listOf(
                e("ana", "A", "X"), e("bia", "A", "X"),
                e("ana", "B", "Y"), e("bia", "B", "Y"), e("cai", "B", "Y"),
            ),
            selfId = "dani",
        )
        assertEquals(listOf("B", "A"), common.map { it.pick.title })
        assertEquals("ana", common.first().pick.ownerId)
    }

    @Test
    fun semTituloNaoCompara() {
        assertTrue(commonTracks(listOf(e("ana", "", "X"), e("bia", "", "X")), "ana").isEmpty())
        assertTrue(commonTracks(listOf(e("ana", "(demo)", "X"), e("bia", "(demo)", "X")), "ana").isEmpty())
    }
}
