// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.library

import android.graphics.Bitmap
import com.boomlistener.core.model.Track
import com.boomlistener.core.player.PlaybackController
import com.boomlistener.core.player.PlaybackState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.boomlistener.data.library.LibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

internal class FakeLibraryRepository(private val tracks: List<Track>) : LibraryRepository {
    override suspend fun getTracks(): List<Track> = tracks
    override suspend fun loadArtwork(trackUri: String, sizePx: Int): Bitmap? = null
}

internal class FakePlaybackController : PlaybackController {
    var lastQueue: List<Track> = emptyList()
    var lastIndex: Int = -1
    var lastShuffled: List<Track> = emptyList()
    override val state: StateFlow<PlaybackState> = MutableStateFlow(PlaybackState())
    override fun play(tracks: List<Track>, startIndex: Int) {
        lastQueue = tracks
        lastIndex = startIndex
    }
    override fun playShuffled(tracks: List<Track>) {
        lastShuffled = tracks
    }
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

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun comecaCarregando() = runTest(dispatcher) {
        val viewModel = LibraryViewModel(FakeLibraryRepository(emptyList()), FakePlaybackController())
        assertTrue(viewModel.uiState.value is LibraryUiState.Loading)
    }

    @Test
    fun fotoDoArtistaPeloNomeNoDeezer() = runTest(dispatcher) {
        val asked = mutableListOf<String>()
        val viewModel = LibraryViewModel(
            FakeLibraryRepository(emptyList()),
            FakePlaybackController(),
            artistPhoto = { name, _ -> asked += name; null },
        )
        viewModel.artistImage("Sh0tty", 120, coverFallback = false)
        assertEquals(listOf("Sh0tty"), asked)
        // Sem nome não pergunta nada; e uma falha vira "sem foto" (fica a capa).
        viewModel.artistImage("  ", 120, coverFallback = true)
        assertEquals(listOf("Sh0tty"), asked)
        val failing = LibraryViewModel(
            FakeLibraryRepository(emptyList()),
            FakePlaybackController(),
            artistPhoto = { _, _ -> error("sem internet") },
        )
        assertEquals(null, failing.artistImage("Djavan", 120, coverFallback = true))
    }

    @Test
    fun carregaEFiltra() = runTest(dispatcher) {
        val player = FakePlaybackController()
        val viewModel = LibraryViewModel(
            FakeLibraryRepository(listOf(track(1, "Açaí"), track(2, "Oceano"), track(3, "Oração"))),
            player,
        )
        // Mantém o StateFlow ativo durante o teste.
        backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.load()
        val loaded = viewModel.uiState.first { it is LibraryUiState.Success } as LibraryUiState.Success
        assertEquals(3, loaded.tracks.size)

        // Tocar sem busca: a fila é a lista inteira.
        viewModel.play(loaded.tracks[1])
        assertEquals(3, player.lastQueue.size)
        assertEquals(1, player.lastIndex)

        viewModel.onQueryChange("oce")
        val filtered = viewModel.uiState.value as LibraryUiState.Success
        assertEquals(listOf(2L), filtered.tracks.map { it.id })
        assertEquals(3, filtered.totalCount)

        // Tocar durante a busca: a fila é só o resultado da busca.
        viewModel.play(filtered.tracks[0])
        assertEquals(listOf(2L), player.lastQueue.map { it.id })
        assertEquals(0, player.lastIndex)

        // Aleatório da Biblioteca embaralha tudo, mesmo com a busca ligada (uma busca esquecida não o prende).
        viewModel.shuffleAll()
        assertEquals(listOf(1L, 2L, 3L), player.lastShuffled.map { it.id }.sorted())
    }

    @Test
    fun compartilharUsaABuscaNoYoutubeMusic() = runTest(dispatcher) {
        val song = Track(1, "content://1", "Catharsis", "Chikoi The Maid", null, 0, 180_000, null, null, 0)
        val viewModel = LibraryViewModel(FakeLibraryRepository(listOf(song)), FakePlaybackController())
        assertTrue(viewModel.shareUrl(song).startsWith("https://music.youtube.com/search?q="))
    }

    @Test
    fun refreshRelePorqueMusicaNovaChegouComOAppParado() = runTest(dispatcher) {
        val old = Track(1, "content://1", "Antiga", "Artista", null, 0, 180_000, null, null, 0)
        val new = Track(2, "content://2", "Baixada agora", "Artista", null, 0, 180_000, null, null, 0)
        var current = listOf(old)
        val repository = object : LibraryRepository {
            override suspend fun getTracks(): List<Track> = current
            override suspend fun loadArtwork(trackUri: String, sizePx: Int): Bitmap? = null
        }
        val viewModel = LibraryViewModel(repository, FakePlaybackController())
        val collector = launch { viewModel.uiState.collect {} }

        // Antes da primeira leitura, refresh não faz nada (quem lê é o load).
        viewModel.refresh()
        assertTrue(viewModel.uiState.value is LibraryUiState.Loading)

        viewModel.load()
        current = listOf(old, new)
        viewModel.refresh()
        assertEquals(listOf(1L, 2L), (viewModel.uiState.value as LibraryUiState.Success).tracks.map { it.id })
        collector.cancel()
    }
}
