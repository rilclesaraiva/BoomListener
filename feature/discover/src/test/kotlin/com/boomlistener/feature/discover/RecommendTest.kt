// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.discover

import com.boomlistener.core.model.ExternalArtist
import com.boomlistener.core.model.PopularTrack
import com.boomlistener.core.model.Track
import com.boomlistener.data.wellbeing.ArtistRank
import com.boomlistener.data.wellbeing.RankChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun rank(name: String, plays: Int) = ArtistRank(name, plays, 0, RankChange.None)
private fun artist(id: Long, name: String) = ExternalArtist(id, name, null, 0, null)
private fun track(title: String, artist: String?) = Track(1, "u:$title", title, artist, null, 0, 0, null, null, 0)

class RecommendTest {
    @Test
    fun artistasBaseSomamOGostoDeSempreEODoMes() {
        val seeds = seedsOf(
            allTime = listOf(rank("Djavan", 100), rank("Beyoncé", 50)),
            recent = listOf(rank("Beyonce", 10), rank("Djavan", 2)),
            followed = emptyList(),
        )
        // Beyoncé: 0,5 + 0,5 = 1,0 (acento não separa); Djavan: 1,0 + 0,1 = 1,1.
        assertEquals(listOf("Djavan", "Beyoncé"), seeds.map { it.name })
    }

    @Test
    fun seguidoSemAudicaoEntraComPesoPequeno() {
        val seeds = seedsOf(listOf(rank("Djavan", 10)), emptyList(), listOf("Seu Jorge"))
        assertEquals(listOf("Djavan", "Seu Jorge"), seeds.map { it.name })
    }

    @Test
    fun conhecidosContamCadaArtistaDeUmaTagComVarios() {
        val known = knownArtists(listOf(track("A", "Patricia Janečková, Orchester Viva Music"), track("B", "Djavan feat. Caetano Veloso")), listOf("Seu Jorge"))
        assertTrue("patricia janeckova" in known)
        assertTrue("orchester viva music" in known)
        assertTrue("djavan" in known)
        assertTrue("seu jorge" in known)
    }

    @Test
    fun recomendaOQueVoceNaoTemSemOsBaseNemOsConhecidos() {
        val djavan = SeedArtist("Djavan", 1.0)
        val related = listOf(
            djavan to listOf(artist(1, "Caetano Veloso"), artist(2, "Djavan"), artist(3, "Milton Nascimento"), artist(4, "Gilberto Gil")),
        )
        val known = setOf("caetano veloso")
        val result = recommendArtists(related, known)
        // Caetano já tem; Djavan é o próprio base.
        assertEquals(listOf("Milton Nascimento", "Gilberto Gil"), result.map { it.artist.name })
        assertTrue(result.all { it.becauseOf == "Djavan" })
    }

    @Test
    fun citadoPorDoisArtistasBaseSobe() {
        val a = SeedArtist("A", 1.0)
        val b = SeedArtist("B", 1.0)
        val related = listOf(
            a to listOf(artist(1, "Primeiro"), artist(2, "Comum")),
            b to listOf(artist(3, "Outro"), artist(2, "Comum")),
        )
        val result = recommendArtists(related, emptySet())
        assertEquals("Comum", result.first().artist.name)
    }

    @Test
    fun homonimosEAcentosContamComoUmSo() {
        val seed = SeedArtist("A", 1.0)
        val result = recommendArtists(listOf(seed to listOf(artist(1, "Beyoncé"), artist(2, "BEYONCE"))), emptySet())
        assertEquals(1, result.size)
    }

    @Test
    fun popularesQueVoceNaoTem() {
        val top = listOf(
            PopularTrack(1, "Açaí", null, null, 0, null),
            PopularTrack(2, "Flor de Lis (Remastered)", null, null, 0, null),
            PopularTrack(3, "Oceano", null, null, 0, null),
        )
        val library = listOf(track("Acai", "Djavan"), track("Flor de Lis", "Djavan"), track("Oceano", "Outra Pessoa"))
        val missing = missingPopular("Djavan", top, library)
        // Açaí e Flor de Lis ele tem; Oceano é de outro artista no aparelho, então falta.
        assertEquals(listOf("Oceano"), missing.map { it.title })
        assertEquals("Djavan", missing.first().artistName)
    }
}
