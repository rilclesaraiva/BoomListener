// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.musicbrainz

import org.junit.Assert.assertEquals
import org.junit.Test

class GenreVotesTest {
    @Test
    fun ficamOsComPeloMenos90PorCentoDosVotosDoPrimeiro() {
        val recording = mapOf("math rock" to 10, "rock" to 9, "seen live" to 3)
        assertEquals("Math Rock; Rock", pickGenres(listOf(recording)))
    }

    @Test
    fun votosDeFontesDiferentesSomam() {
        val recording = mapOf("pop" to 2)
        val group = mapOf("pop" to 3, "rock" to 4)
        // pop = 5, rock = 4 → 80% do primeiro: fica só Pop.
        assertEquals("Pop", pickGenres(listOf(recording, group)))
    }

    @Test
    fun maximoDeCincoEmOrdemAlfabetica() {
        val votes = listOf("g", "f", "e", "d", "c", "b", "a").associateWith { 5 }
        assertEquals("C; D; E; F; G", pickGenres(listOf(votes), max = 5))
    }

    @Test
    fun semVotosFicaVazio() {
        assertEquals("", pickGenres(listOf(emptyMap())))
    }

    @Test
    fun maiusculasSiglasEHifen() {
        assertEquals("EDM", titleCaseGenre("edm"))
        assertEquals("J-Pop", titleCaseGenre("j-pop"))
        assertEquals("R&B", titleCaseGenre("r&b"))
        assertEquals("Math Rock", titleCaseGenre(" MATH rock "))
    }
}
