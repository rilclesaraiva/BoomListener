// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.discover

import android.graphics.Bitmap
import com.boomlistener.core.model.ArtistProfile
import com.boomlistener.core.model.ExternalArtist
import com.boomlistener.core.model.PopularTrack
import com.boomlistener.core.model.ReleaseType
import com.boomlistener.core.model.SearchAlbum
import com.boomlistener.core.model.SearchTrack
import com.boomlistener.data.deezer.AlbumResult
import com.boomlistener.data.deezer.DeezerRepository
import com.boomlistener.data.deezer.ProfileResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeDeezer(
    private val artists: List<ExternalArtist>? = emptyList(),
    private val albums: List<SearchAlbum>? = emptyList(),
    private val tracks: List<SearchTrack>? = emptyList(),
) : DeezerRepository {
    val queries = mutableListOf<String>()
    override suspend fun album(albumId: Long) = AlbumResult.Failed
    override suspend fun image(url: String, sizePx: Int): Bitmap? = null
    var profiles: Map<String, ProfileResult> = emptyMap()
    override suspend fun artistProfile(artistName: String) = profiles[artistName] ?: ProfileResult.NotFound
    override suspend fun searchArtists(query: String): List<ExternalArtist>? = artists.also { queries += query }
    override suspend fun searchAlbums(query: String): List<SearchAlbum>? = albums
    override suspend fun searchTracks(query: String): List<SearchTrack>? = tracks
}

@OptIn(ExperimentalCoroutinesApi::class)
class DiscoverViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val artist = ExternalArtist(1, "Djavan", null, 10, null)
    private val album = SearchAlbum(2, "Luz", "Djavan", ReleaseType.Album, null, null)
    private val track = SearchTrack(3, "Açaí", "Djavan", "Luz", null, null)

    private fun kotlinx.coroutines.test.TestScope.started(fake: DeezerRepository): DiscoverViewModel {
        val vm = DiscoverViewModel(fake, debounceMs = 0)
        backgroundScope.launch { vm.state.collect {} }
        return vm
    }

    @Test
    fun semTextoOuComUmaLetraNaoBusca() = runTest {
        val fake = FakeDeezer(listOf(artist))
        val vm = started(fake)
        vm.setQuery("D")
        advanceUntilIdle()
        assertEquals(DiscoverState.Idle, vm.state.value)
        assertTrue(fake.queries.isEmpty())
    }

    @Test
    fun achaArtistasAlbunsEMusicas() = runTest {
        val vm = started(FakeDeezer(listOf(artist), listOf(album), listOf(track)))
        vm.setQuery("  Djavan ")
        advanceUntilIdle()
        val state = vm.state.value
        assertTrue(state is DiscoverState.Found)
        state as DiscoverState.Found
        assertEquals(listOf(artist), state.results.artists)
        assertEquals(listOf(album), state.results.albums)
        assertEquals(listOf(track), state.results.tracks)
    }

    @Test
    fun semResultadoEmNenhumaLista() = runTest {
        val vm = started(FakeDeezer())
        vm.setQuery("xyzxyz")
        advanceUntilIdle()
        assertEquals(DiscoverState.NoResults, vm.state.value)
    }

    @Test
    fun falhouEmTudoViraFalha() = runTest {
        val vm = started(FakeDeezer(null, null, null))
        vm.setQuery("Djavan")
        advanceUntilIdle()
        assertEquals(DiscoverState.Failed, vm.state.value)
    }

    @Test
    fun umaListaFalharNaoDerrubaAsOutras() = runTest {
        val vm = started(FakeDeezer(artists = null, albums = listOf(album), tracks = null))
        vm.setQuery("Luz")
        advanceUntilIdle()
        val state = vm.state.value as DiscoverState.Found
        assertTrue(state.results.artists.isEmpty())
        assertEquals(listOf(album), state.results.albums)
    }

    @Test
    fun compartilharMandaOLinkDeBuscaDoYoutubeMusic() {
        val url = DiscoverViewModel(FakeDeezer()).shareUrl("Açaí", "Djavan")
        assertTrue(url.startsWith("https://music.youtube.com/search?q="))
    }

    @Test
    fun paraVoceRecomendaParecidosQueVoceNaoTem() = runTest {
        val seed = ExternalArtist(10, "Djavan", null, 0, null)
        val fake = FakeDeezer()
        fake.profiles = mapOf(
            "Djavan" to ProfileResult.Found(
                ArtistProfile(
                    artist = seed,
                    topTracks = listOf(PopularTrack(1, "Oceano", null, null, 0, null)),
                    releases = emptyList(),
                    related = listOf(ExternalArtist(11, "Seu Jorge", null, 0, null), ExternalArtist(12, "Gilberto Gil", null, 0, null)),
                ),
            ),
        )
        val taste = Taste(listOf(SeedArtist("Djavan", 1.0)), known = setOf("gilberto gil"), tracks = emptyList())
        val vm = DiscoverViewModel(fake, taste = { taste }, debounceMs = 0)
        backgroundScope.launch { vm.forYou.collect {} }
        advanceUntilIdle()
        val state = vm.forYou.value as ForYouState.Ready
        assertEquals(listOf("Seu Jorge"), state.artists.map { it.artist.name })
        assertEquals(listOf("Oceano"), state.songs.map { it.title })
    }

    @Test
    fun semParecidosNoDeezerUsaOsDoListenBrainzTrazidosPeloNome() = runTest {
        val seed = ExternalArtist(10, "Portishead", null, 0, null)
        val fake = FakeDeezer(artists = listOf(ExternalArtist(30, "Björk", null, 0, null), ExternalArtist(31, "Bjork Tribute", null, 0, null)))
        fake.profiles = mapOf(
            "Portishead" to ProfileResult.Found(ArtistProfile(artist = seed, topTracks = emptyList(), releases = emptyList(), related = emptyList())),
        )
        val taste = Taste(listOf(SeedArtist("Portishead", 1.0)), known = setOf("massive attack"), tracks = emptyList())
        val vm = DiscoverViewModel(
            fake,
            taste = { taste },
            // Acento e caixa diferentes do nome do Deezer: casa pelo nome normalizado.
            similarNames = { listOf("Massive Attack", "BJÖRK") },
            debounceMs = 0,
        )
        backgroundScope.launch { vm.forYou.collect {} }
        advanceUntilIdle()
        val state = vm.forYou.value as ForYouState.Ready
        // "Massive Attack" o Deezer nem devolve na busca (e já é conhecido); fica só a Björk, com o id do Deezer.
        assertEquals(listOf("Björk"), state.artists.map { it.artist.name })
        assertEquals(30L, state.artists.first().artist.id)
    }

    @Test
    fun deezerComParecidosNaoChamaOListenBrainz() = runTest {
        val seed = ExternalArtist(10, "Djavan", null, 0, null)
        val fake = FakeDeezer()
        fake.profiles = mapOf(
            "Djavan" to ProfileResult.Found(
                ArtistProfile(seed, emptyList(), emptyList(), listOf(ExternalArtist(11, "Seu Jorge", null, 0, null))),
            ),
        )
        var asked = 0
        val taste = Taste(listOf(SeedArtist("Djavan", 1.0)), known = emptySet(), tracks = emptyList())
        val vm = DiscoverViewModel(fake, taste = { taste }, similarNames = { asked++; emptyList() }, debounceMs = 0)
        backgroundScope.launch { vm.forYou.collect {} }
        advanceUntilIdle()
        assertEquals(0, asked)
        assertEquals(listOf("Seu Jorge"), (vm.forYou.value as ForYouState.Ready).artists.map { it.artist.name })
    }

    @Test
    fun paraVoceSemEscutaFicaVazio() = runTest {
        val vm = DiscoverViewModel(FakeDeezer(), debounceMs = 0)
        advanceUntilIdle()
        assertEquals(ForYouState.Empty, vm.forYou.value)
    }
}
