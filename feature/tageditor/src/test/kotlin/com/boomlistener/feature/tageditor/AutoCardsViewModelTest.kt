// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

import android.graphics.Bitmap
import com.boomlistener.core.model.TagSuggestion
import com.boomlistener.core.model.Track
import com.boomlistener.core.model.TrackTags
import com.boomlistener.core.player.PlaybackController
import com.boomlistener.core.player.PlaybackState
import com.boomlistener.data.deezer.AlbumResult
import com.boomlistener.data.deezer.DeezerRepository
import com.boomlistener.data.deezer.LocalTrackInfo
import com.boomlistener.data.deezer.ProfileResult
import com.boomlistener.data.deezer.TrackCandidate
import com.boomlistener.data.deezer.TrackSearchResult
import com.boomlistener.data.deezer.TrackTagsResult
import com.boomlistener.data.lastfm.BioResult
import com.boomlistener.data.lastfm.LastfmRepository
import com.boomlistener.data.library.LibraryRepository
import com.boomlistener.data.tags.CoverEdit
import com.boomlistener.data.tags.TagsReadResult
import com.boomlistener.data.tags.TagsRepository
import com.boomlistener.data.tags.TagsWriteResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FileTags(private val files: Map<String, TrackTags>) : TagsRepository {
    val written = mutableListOf<Pair<String, TrackTags>>()
    var groupRequests = 0
    override suspend fun read(uri: String) =
        files[uri]?.let { TagsReadResult.Found(it, cover = null, durationMs = 200_000) } ?: TagsReadResult.Failed
    override suspend fun readLyrics(uri: String): String? = null
    override suspend fun write(uri: String, tags: TrackTags, cover: CoverEdit): TagsWriteResult {
        written += uri to tags
        return TagsWriteResult.Success
    }
}

private class FileLibrary : LibraryRepository {
    val changed = mutableListOf<String>()
    override suspend fun getTracks(): List<Track> = emptyList()
    override suspend fun loadArtwork(trackUri: String, sizePx: Int): Bitmap? = null
    override fun notifyChanged(trackUri: String) {
        changed += trackUri
    }
}

private class QuietPlayer : PlaybackController {
    override val state: StateFlow<PlaybackState> = MutableStateFlow(PlaybackState())
    override fun play(tracks: List<Track>, startIndex: Int) = Unit
    override fun playShuffled(tracks: List<Track>) = Unit
    override fun togglePlayPause() = Unit
    override fun playQueueItem(index: Int) = Unit
    override fun moveQueueItem(from: Int, to: Int) = Unit
    override fun removeQueueItem(index: Int) = Unit
    override fun next() = Unit
    override fun previous() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun toggleShuffle() = Unit
    override fun cycleRepeatMode() = Unit
    override fun stop() = Unit
}

private fun cand(id: Long, confidence: Float) = TrackCandidate(
    trackId = id, albumId = id * 10, title = "Açaí", artist = "Djavan", album = "Luz",
    coverUrl = null, durationMs = 200_000, link = null, confidence = confidence,
)

private val officialTags = TrackTags(
    title = "Açaí", artist = "Djavan", album = "Luz", albumArtist = "Djavan", year = "1982", genre = "MPB",
    trackNumber = "3", trackTotal = "9",
)

private class CardsDeezer(private val search: TrackSearchResult) : DeezerRepository {
    override suspend fun artistProfile(artistName: String) = ProfileResult.NotFound
    override suspend fun album(albumId: Long) = AlbumResult.Failed
    override suspend fun image(url: String, sizePx: Int): Bitmap? = null
    override suspend fun searchTrack(local: LocalTrackInfo) = search
    override suspend fun trackTags(candidate: TrackCandidate) = TrackTagsResult.Found(
        TagSuggestion(officialTags, coverUrl = null, durationMs = 200_000, confidence = candidate.confidence, source = "Deezer", link = null),
    )
}

private class NoGenres : LastfmRepository {
    override suspend fun artistBio(artistName: String, language: String) = BioResult.NotFound
    override suspend fun trackTags(artistName: String, title: String) = emptyList<String>()
}

@OptIn(ExperimentalCoroutinesApi::class)
class AutoCardsViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val bare = TrackTags(title = "Açaí", artist = "Djavan")
    private val songs = listOf(AuditSong("u1", "Açaí", "Djavan"), AuditSong("u2", "Sina", "Djavan"))

    private fun vm(
        search: TrackSearchResult = TrackSearchResult.Found(listOf(cand(1, 0.95f))),
        files: Map<String, TrackTags> = mapOf("u1" to bare, "u2" to bare),
        tags: FileTags = FileTags(files),
        library: FileLibrary = FileLibrary(),
        list: List<AuditSong> = songs,
    ) = AutoCardsViewModel(list, tags, library, CardsDeezer(search), NoGenres(), QuietPlayer())

    @Test
    fun resultadoClaroViraCartaProntaComOQueMuda() {
        val vm = vm()
        val state = vm.state.value
        assertEquals(2, state.deck.size)
        val outcome = state.deck.first().outcome(fillOnly = true)!!
        assertTrue(outcome.hasChanges)
        assertEquals("Luz", outcome.tags.album)
    }

    @Test
    fun aceitarNaoGravaEGravarGravaTudoDeUmaVez() = runTest {
        val tags = FileTags(mapOf("u1" to bare, "u2" to bare))
        val library = FileLibrary()
        val vm = vm(tags = tags, library = library)
        vm.accept()
        vm.accept()
        assertEquals(2, vm.state.value.accepted)
        assertTrue(tags.written.isEmpty()) // aceitar não grava
        vm.commit()
        val event = vm.events.first()
        assertTrue(event is AutoCardsEvent.Written)
        assertEquals(2, (event as AutoCardsEvent.Written).saved)
        assertEquals(listOf("u1", "u2"), tags.written.map { it.first })
        assertEquals("Luz", tags.written.first().second.album)
        assertEquals(listOf("u1", "u2"), library.changed)
        assertEquals(0, vm.state.value.accepted)
        assertFalse(vm.state.value.writing)
    }

    @Test
    fun esquerdaDeixaParaDepoisEDesfazerTrazDeVolta() {
        val vm = vm()
        vm.skip()
        assertEquals(listOf("u1"), vm.skippedList())
        assertEquals(1, vm.state.value.deck.size)
        vm.undo()
        assertTrue(vm.skippedList().isEmpty())
        assertEquals("u1", vm.state.value.deck.first().uri)
        vm.accept()
        vm.undo()
        assertEquals(0, vm.state.value.accepted)
        assertFalse(vm.state.value.canUndo)
    }

    @Test
    fun semResultadoNaoViraCarta() {
        val state = vm(search = TrackSearchResult.NotFound).state.value
        assertTrue(state.deck.isEmpty())
        assertEquals(2, state.noResult)
        assertTrue(state.finished)
    }

    @Test
    fun arquivoJaCertoNaoViraCarta() {
        val state = vm(files = mapOf("u1" to officialTags, "u2" to officialTags)).state.value
        assertTrue(state.deck.isEmpty())
        assertEquals(2, state.alreadyRight)
        assertTrue(state.finished)
    }

    @Test
    fun duvidaViraCartaDeEscolhaEEscolherDeixaPronta() {
        val vm = vm(search = TrackSearchResult.Found(listOf(cand(1, 0.9f), cand(2, 0.88f))), list = songs.take(1))
        val front = vm.state.value.deck.first()
        assertTrue(front.body is CardBody.Choose)
        vm.accept() // sem escolher, aceitar não faz nada
        assertEquals(0, vm.state.value.accepted)
        assertEquals(1, vm.state.value.deck.size)
        vm.choose((front.body as CardBody.Choose).candidates.first())
        assertTrue(vm.state.value.deck.first().body is CardBody.Ready)
    }

    @Test
    fun semInternetTresVezesMostraSemConexao() {
        val many = (1..5).map { AuditSong("u$it", "Açaí", "Djavan") }
        val vm = vm(search = TrackSearchResult.Failed, files = many.associate { it.uri to bare }, list = many)
        assertTrue(vm.state.value.offline)
        assertTrue(vm.state.value.deck.isEmpty())
    }
}
