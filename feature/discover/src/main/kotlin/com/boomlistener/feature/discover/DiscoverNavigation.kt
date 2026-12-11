// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.discover

import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.boomlistener.core.common.navigateOnce
import com.boomlistener.core.designsystem.component.BoomNavScreen
import com.boomlistener.data.deezer.DeezerData
import com.boomlistener.data.library.LibraryData
import com.boomlistener.data.listenbrainz.ListenBrainzData
import com.boomlistener.data.musicbrainz.MusicBrainzData
import com.boomlistener.data.releases.ReleasesData
import com.boomlistener.data.wellbeing.DailyStatsData
import com.boomlistener.data.wellbeing.StatsPeriod
import com.boomlistener.data.wellbeing.computeStatsReport
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

const val DISCOVER_ROUTE = "discover"

/** Descobrir: abre pelo ícone de bússola ao lado do sino (não é uma aba). */
fun NavController.navigateToDiscover() = navigateOnce(DISCOVER_ROUTE) { launchSingleTop = true }

fun NavGraphBuilder.discoverScreen(
    onBack: () -> Unit,
    onOpenAlbum: (albumId: Long, artistName: String) -> Unit,
    onOpenArtist: (artistName: String) -> Unit,
) {
    composable(DISCOVER_ROUTE) {
        val context = LocalContext.current.applicationContext
        val viewModel = viewModel { DiscoverViewModel(DeezerData.repository(context), taste = { loadTaste(context) }, similarNames = { similarNamesOf(context, it) }) }
        BoomNavScreen(this) {
            DiscoverScreen(
                viewModel = viewModel,
                onOpenArtist = onOpenArtist,
                onOpenAlbum = onOpenAlbum,
                onBack = onBack,
            )
        }
    }
}

/** Lê o gosto da pessoa nos dados do aparelho (escuta, músicas e artistas seguidos). */
private suspend fun loadTaste(context: android.content.Context): Taste = withContext(Dispatchers.Default) {
    val tracks = LibraryData.repository(context).getTracks()
    val followed = ReleasesData.follows(context).followed.first().map { it.name }
    val summary = DailyStatsData.repository(context).summary.first()
    val durations = tracks.associate { it.uri to it.durationMs }
    val durationOf = { uri: String -> durations[uri] ?: 0L }
    val today = LocalDate.now()
    Taste(
        seeds = seedsOf(
            allTime = computeStatsReport(summary, StatsPeriod.AllTime, today, durationOf).artists,
            recent = computeStatsReport(summary, StatsPeriod.Last4Weeks, today, durationOf).artists,
            followed = followed,
        ),
        known = knownArtists(tracks, followed),
        tracks = tracks,
    )
}

/** Artistas parecidos pelo ListenBrainz: acha o MBID no MusicBrainz e pede os parecidos (nomes, do mais para o menos). */
private suspend fun similarNamesOf(context: android.content.Context, artistName: String): List<String> {
    val mbid = MusicBrainzData.repository(context).findArtistId(artistName) ?: return emptyList()
    return ListenBrainzData.repository(context).similarArtists(mbid).map { it.name }
}
