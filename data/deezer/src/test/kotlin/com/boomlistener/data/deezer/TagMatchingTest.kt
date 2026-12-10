// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.deezer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TagMatchingTest {

    private fun candidate(
        id: Long,
        title: String,
        artist: String,
        album: String = "Álbum",
        durationMs: Long = 200_000,
    ) = TrackCandidate(id, albumId = id * 10, title, artist, album, coverUrl = null, durationMs, link = null)

    @Test
    fun tituloComparavelIgnoraEnfeites() {
        assertEquals("acai", comparableSongTitle("03 - Açaí [Official Audio]"))
        assertEquals("oceano", comparableSongTitle("Oceano (feat. Caetano Veloso)"))
        assertEquals("nao e proibido", comparableSongTitle("Não É Proibido!"))
    }

    @Test
    fun mesmaMusicaComAcentoDiferenteBateAlto() {
        val local = LocalTrackInfo("Acai", "Djavan", "Luz", 200_000)
        val confidence = matchConfidence(local, candidate(1, "Açaí", "Djavan", "Luz", 201_000))
        assertTrue(confidence >= AUTO_PICK_CONFIDENCE)
    }

    @Test
    fun artistaHomonimoDeTituloFicaDeFora() {
        // Duas músicas chamadas "Catharsis", de artistas diferentes.
        val local = LocalTrackInfo("Catharsis", "Chikoi The Maid", null, 180_000)
        val ranked = rankCandidates(
            local,
            listOf(candidate(1, "Catharsis", "Outra Banda", durationMs = 180_000), candidate(2, "Catharsis", "Chikoi The Maid", durationMs = 181_000)),
        )
        assertEquals(listOf(2L), ranked.map { it.trackId })
    }

    @Test
    fun featNoArtistaAindaBate() {
        val local = LocalTrackInfo("Envolver", "Anitta feat. Alguém", null, 193_000)
        val confidence = matchConfidence(local, candidate(1, "Envolver", "Anitta", durationMs = 193_500))
        assertTrue(confidence >= AUTO_PICK_CONFIDENCE)
    }

    @Test
    fun versaoAoVivoComDuracaoMuitoDiferenteFicaAbaixo() {
        val local = LocalTrackInfo("Oceano", "Djavan", null, 260_000)
        val studio = matchConfidence(local, candidate(1, "Oceano", "Djavan", durationMs = 259_000))
        val live = matchConfidence(local, candidate(2, "Oceano (Ao Vivo)", "Djavan", durationMs = 330_000))
        assertTrue(studio > live)
        assertTrue(live < AUTO_PICK_CONFIDENCE)
    }

    @Test
    fun semArtistaNoArquivoAindaAchaPeloTituloEDuracao() {
        val local = LocalTrackInfo("Conviction", null, null, 243_000)
        val confidence = matchConfidence(local, candidate(1, "Conviction", "Chikoi The Maid", durationMs = 243_000))
        assertTrue(confidence >= MIN_CONFIDENCE)
    }

    @Test
    fun rankingSemRepetirNoMesmoAlbum() {
        val local = LocalTrackInfo("Blink", "Chikoi The Maid", null, 200_000)
        val same = candidate(1, "Blink", "Chikoi The Maid")
        val ranked = rankCandidates(local, listOf(same, same.copy(trackId = 99)))
        assertEquals(1, ranked.size)
    }

    @Test
    fun remixDoArtistaComOutroArtistaPrincipalApareceNasMusicasDele() {
        // "Vertigo (Lover Girl Remix)" do Dxrkaii: no Deezer o artista principal é outro.
        val local = LocalTrackInfo("Vertigo (Lover Girl Remix)", "Dxrkaii", "Vertigo (Lover Girl Remix)", 127_000)
        val tracks = listOf(
            candidate(1, "Vertigo (Lover Girl Remix)", "Outra Pessoa", durationMs = 127_000),
            candidate(2, "New Jeans (Jersey Club)", "Dxrkaii", durationMs = 110_000),
        )
        // Pela busca comum, o artista diferente derruba a música.
        assertTrue(rankCandidates(local, tracks).isEmpty())
        // Nas músicas da página do artista, ela é encontrada.
        val ranked = rankArtistTracks(local, "Dxrkaii", tracks)
        assertEquals(1L, ranked.first().trackId)
        assertTrue(ranked.first().confidence >= AUTO_PICK_CONFIDENCE)
    }

    @Test
    fun soPalavraSoltaEmComumNaoContaComoAMesmaMusica() {
        // "SKY.exe (Slowed)" do Alucard não é "MONTAGEM DEMORA (Slowed)" dele.
        val local = LocalTrackInfo("SKY.exe (Slowed)", "Alucard", "SKY.exe", 78_000)
        val ranked = rankCandidates(
            local,
            listOf(
                candidate(1, "MONTAGEM DEMORA (Slowed)", "Alucard", durationMs = 79_000),
                candidate(2, "MTG ROSA (Slowed)", "Alucard", durationMs = 80_000),
                candidate(3, "SKY.exe (Slowed)", "Alucard", album = "SKY.exe", durationMs = 78_000),
            ),
        )
        assertEquals(listOf(3L), ranked.map { it.trackId })
    }

    @Test
    fun albunsOndeProcurarAMusica() {
        val local = LocalTrackInfo("SKY.exe (Slowed)", "Alucard", null, 78_000)
        fun release(id: Long, title: String) =
            com.boomlistener.core.model.Release(id, title, com.boomlistener.core.model.ReleaseType.EP, null, null, null)
        val releases = listOf(release(1, "SUCKERPUNCH"), release(2, "SKY.exe"), release(3, "MONTAGEM DELIRANTE"), release(4, "SKY Remixes"))
        // Pelo nome da música (sem álbum no arquivo): o "SKY.exe", não outros que só começam com "SKY".
        assertEquals(listOf(2L), albumsForTrack(local, releases).map { it.id })
        // Pelo álbum do arquivo, ignorando "- EP" e maiúsculas.
        val withAlbum = local.copy(title = "Outra", album = "Montagem Delirante - EP")
        assertEquals(listOf(3L), albumsForTrack(withAlbum, releases).map { it.id })
    }

    @Test
    fun variosArtistasBatemComUmDeles() {
        assertEquals(0.8f, artistSimilarity("Salako, Ziahfyah y ELHAE", "ELHAE"), 0.001f)
        assertEquals(0.8f, artistSimilarity("Salako, Ziahfyah y ELHAE", "Ziahfyah"), 0.001f)
        assertEquals(0f, artistSimilarity("Salako, Ziahfyah y ELHAE", "Anitta"), 0.001f)
    }

    @Test
    fun hashtagNoTituloNaoAtrapalha() {
        assertEquals("do tha thing", comparableSongTitle("Do Tha Thing #JerseyClub"))
        assertEquals("Do Tha Thing", searchableSongTitle("Do Tha Thing #JerseyClub"))
        assertEquals("we are 1", comparableSongTitle("We Are #1"))
    }

    @Test
    fun albumDoArquivoDesempataSingleEAlbum() {
        val local = LocalTrackInfo("Blink", "Chikoi The Maid", "Blink Album", 200_000)
        val album = candidate(1, "Blink", "Chikoi The Maid", album = "Blink Album")
        val single = candidate(2, "Blink", "Chikoi The Maid", album = "Blink")
        assertTrue(matchConfidence(local, album) - matchConfidence(local, single) >= MIN_MARGIN)
        val ranked = rankCandidates(local, listOf(single, album))
        assertEquals(1L, ranked.first().trackId)
        assertTrue(hasClearWinner(local, ranked))
    }

    @Test
    fun albumNaoEhMaisCortadoEmUm() {
        // Antes: título 0,45 + artista 0,35 + duração 0,2 já davam 1,0 e o bônus do álbum sumia.
        val local = LocalTrackInfo("Blink", "Chikoi The Maid", "Certo", 200_000)
        val right = matchConfidence(local, candidate(1, "Blink", "Chikoi The Maid", album = "Certo"))
        val wrong = matchConfidence(local, candidate(2, "Blink", "Chikoi The Maid", album = "Outro"))
        assertTrue(right > wrong)
    }

    @Test
    fun anoENumeroDaFaixaAjudam() {
        val local = LocalTrackInfo("Blink", "Chikoi The Maid", null, 200_000, year = "2021", trackNumber = 3, trackTotal = 10)
        val a = candidate(1, "Blink", "Chikoi The Maid").copy(year = "2021", trackNumber = 3, trackTotal = 10)
        val b = candidate(2, "Blink", "Chikoi The Maid").copy(year = "2015", trackNumber = 1, trackTotal = 1)
        assertTrue(matchConfidence(local, a) > matchConfidence(local, b))
    }

    @Test
    fun penalidadeDeDuracaoComoOPicard() {
        assertEquals(1f, durationPenalty(60_000), 0.0001f)
        assertEquals(0.3f, durationPenalty(600_000), 0.0001f)
        assertEquals(0.65f, durationPenalty(330_000), 0.0001f)
    }

    @Test
    fun aoVivoLongoNaoPassaDoLimiteDeEscolhaSozinha() {
        val local = LocalTrackInfo("Oceano", "Djavan", null, 200_000)
        val live = candidate(1, "Oceano", "Djavan", durationMs = 560_000)
        assertTrue(matchConfidence(local, live) < AUTO_PICK_CONFIDENCE)
    }

    @Test
    fun semDuracaoNoArquivoNaoPenaliza() {
        val local = LocalTrackInfo("Oceano", "Djavan", null, 0)
        assertTrue(matchConfidence(local, candidate(1, "Oceano", "Djavan", durationMs = 560_000)) >= AUTO_PICK_CONFIDENCE)
    }

    @Test
    fun empateDesfeitoPeloTipoDeLancamento() {
        val local = LocalTrackInfo("Blink", "Chikoi The Maid", null, 200_000)
        val single = candidate(1, "Blink", "Chikoi The Maid").copy(albumType = "single")
        val album = candidate(2, "Blink", "Chikoi The Maid").copy(albumType = "album")
        val ranked = rankCandidates(local, listOf(single, album))
        assertEquals(2L, ranked.first().trackId)
        assertTrue(hasClearWinner(local, ranked))
    }

    @Test
    fun empateSemNenhumSinalContinuaSendoDuvida() {
        val local = LocalTrackInfo("Blink", "Chikoi The Maid", null, 200_000)
        val ranked = rankCandidates(local, listOf(candidate(1, "Blink", "Chikoi The Maid"), candidate(2, "Blink", "Chikoi The Maid")))
        assertTrue(!hasClearWinner(local, ranked))
    }

    @Test
    fun albumJaEscolhidoParaOutraMusicaDesempata() {
        val local = LocalTrackInfo("Blink", "Chikoi The Maid", null, 200_000, likelyAlbumIds = setOf(20L))
        val ranked = rankCandidates(local, listOf(candidate(1, "Blink", "Chikoi The Maid"), candidate(2, "Blink", "Chikoi The Maid")))
        assertEquals(20L, ranked.first().albumId)
        assertTrue(hasClearWinner(local, ranked))
    }
}
