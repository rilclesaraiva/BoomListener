// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

import android.graphics.Bitmap
import com.boomlistener.core.model.TagSuggestion
import com.boomlistener.core.model.TrackTags
import com.boomlistener.data.deezer.AlbumResult
import com.boomlistener.data.deezer.DeezerRepository
import com.boomlistener.data.deezer.LocalTrackInfo
import com.boomlistener.data.deezer.ProfileResult
import com.boomlistener.data.deezer.TrackCandidate
import com.boomlistener.data.deezer.TrackSearchResult
import com.boomlistener.data.deezer.TrackTagsResult
import com.boomlistener.data.lastfm.BioResult
import com.boomlistener.data.lastfm.LastfmRepository
import com.boomlistener.data.musicbrainz.MbArtistResult
import com.boomlistener.data.musicbrainz.MbRecording
import com.boomlistener.data.musicbrainz.MbSearchResult
import com.boomlistener.data.musicbrainz.MusicBrainzRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val local = LocalTrackInfo("Açaí", "Djavan", "Luz", 200_000)

private fun cand(id: Long, confidence: Float) = TrackCandidate(
    trackId = id, albumId = id * 10, title = "Açaí", artist = "Djavan", album = "Luz",
    coverUrl = "https://cdn/c$id.jpg", durationMs = 200_000, link = null, confidence = confidence,
)

private class SearchDeezer(
    private val search: TrackSearchResult,
    private val tags: TrackTagsResult? = null,
) : DeezerRepository {
    override suspend fun artistProfile(artistName: String) = ProfileResult.NotFound
    override suspend fun album(albumId: Long) = AlbumResult.Failed
    override suspend fun image(url: String, sizePx: Int): Bitmap? = null
    override suspend fun searchTrack(local: LocalTrackInfo) = search
    override suspend fun trackTags(candidate: TrackCandidate) = tags ?: TrackTagsResult.Failed
    override suspend fun imageBytes(url: String): ByteArray = byteArrayOf(7, 7)
}

private class Genres(private val tags: List<String>) : LastfmRepository {
    override suspend fun artistBio(artistName: String, language: String) = BioResult.NotFound
    override suspend fun trackTags(artistName: String, title: String) = tags
}

private class GenreMusicBrainz(private val genre: String) : MusicBrainzRepository {
    override suspend fun searchRecordings(title: String, artist: String?) = MbSearchResult.NotFound
    override suspend fun genres(title: String, artist: String?, known: MbRecording?) = genre
    override suspend fun coverBytes(recording: MbRecording): ByteArray? = null
    override suspend fun artistProfile(artistName: String, localAlbums: List<String>) = MbArtistResult.NotFound
}

class TagFinderTest {
    private fun finder(search: TrackSearchResult, tags: TrackTagsResult? = null, genre: String = "") =
        TagFinder(SearchDeezer(search, tags), Genres(emptyList()), if (genre.isEmpty()) null else GenreMusicBrainz(genre))

    @Test
    fun resultadoClaroComFolgaViraClear() = runTest {
        val result = finder(TrackSearchResult.Found(listOf(cand(1, 0.95f), cand(2, 0.5f)))).find(local)
        assertTrue(result is FindResult.Clear)
        assertEquals(1L, (result as FindResult.Clear).best.trackId)
        assertEquals(listOf(1L, 2L), result.all.map { it.trackId })
    }

    @Test
    fun duasOpcoesParecidasViramDuvida() = runTest {
        val result = finder(TrackSearchResult.Found(listOf(cand(1, 0.9f), cand(2, 0.89f)))).find(local)
        assertTrue(result is FindResult.Unsure)
    }

    @Test
    fun diferencaPequenaMasReal_naoPergunta() = runTest {
        val result = finder(TrackSearchResult.Found(listOf(cand(1, 0.95f), cand(2, 0.9f)))).find(local)
        assertTrue(result is FindResult.Clear)
    }

    @Test
    fun confiancaBaixaViraDuvida() = runTest {
        assertTrue(finder(TrackSearchResult.Found(listOf(cand(1, 0.6f)))).find(local) is FindResult.Unsure)
    }

    @Test
    fun semResultadoESemReservaEhNaoEncontrado() = runTest {
        assertEquals(FindResult.NotFound, finder(TrackSearchResult.NotFound).find(local))
    }

    @Test
    fun deezerForaDoArESemReservaEhFalha() = runTest {
        assertEquals(FindResult.Failed, finder(TrackSearchResult.Failed).find(local))
    }

    @Test
    fun propostaTrazGeneroDoMusicBrainzCapaEOutrasOpcoes() = runTest {
        val official = TagSuggestion(
            tags = TrackTags(title = "Açaí", artist = "Djavan", album = "Luz", year = "1982", genre = "Pop"),
            coverUrl = "https://cdn/c1.jpg", durationMs = 200_000, confidence = 0.95f, source = "Deezer", link = null,
        )
        val finder = finder(TrackSearchResult.NotFound, TrackTagsResult.Found(official), genre = "MPB; Samba")
        val all = listOf(cand(1, 0.95f), cand(2, 0.5f))
        val proposal = finder.propose(all.first(), all)
        assertNotNull(proposal)
        assertEquals("MPB; Samba", proposal!!.official.genre) // votos do MusicBrainz, não o "Pop" do Deezer
        assertEquals("1982", proposal.official.year)
        assertArrayEquals(byteArrayOf(7, 7), proposal.cover)
        assertEquals(listOf(2L), proposal.others.map { it.trackId })
    }

    @Test
    fun propostaSemRespostaDaFonteEhNula() = runTest {
        assertNull(finder(TrackSearchResult.NotFound).propose(cand(1, 0.9f), listOf(cand(1, 0.9f))))
    }
}
