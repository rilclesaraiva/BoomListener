// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.library

import com.boomlistener.core.designsystem.component.BoomNavScreen
import com.boomlistener.core.common.popBackStackOnce
import com.boomlistener.core.common.navigateOnce
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.boomlistener.core.model.Track
import com.boomlistener.core.player.PlayerConnection
import com.boomlistener.data.deezer.DeezerData
import com.boomlistener.data.deezer.artistLatestCover
import com.boomlistener.data.deezer.artistPicture
import com.boomlistener.data.library.FavoritesData
import com.boomlistener.data.library.CollectionsLayoutData
import com.boomlistener.data.library.LibraryData
import com.boomlistener.data.library.PlaylistData

/** Aba Início: a lista de músicas. */
const val LIBRARY_ROUTE = "library"

/** Aba Biblioteca: gêneros, artistas, playlists e álbuns. */
const val COLLECTIONS_ROUTE = "collections"

private const val ARG_KEY = "key"
private const val GENRE_ROUTE = "collections/genre?$ARG_KEY={$ARG_KEY}"
private const val ALBUM_ROUTE = "collections/album?$ARG_KEY={$ARG_KEY}"
private const val PLAYLIST_ROUTE = "collections/playlist?$ARG_KEY={$ARG_KEY}"
private const val FAVORITES_ROUTE = "collections/favorites?$ARG_KEY={$ARG_KEY}"

/** Abre a lista de favoritas (Biblioteca → Playlists). */
fun NavController.navigateToFavorites() = openCollection("favorites", "all")

private fun NavController.openCollection(base: String, key: String) =
    navigateOnce("collections/$base?$ARG_KEY=" + Uri.encode(key))

fun NavGraphBuilder.libraryScreen(
    navController: NavController,
    onOpenArtist: (artistName: String) -> Unit,
    onEditTags: (Track) -> Unit,
    onEditTagsMany: (List<String>) -> Unit,
    onOpenDiscover: () -> Unit,
    onOpenReleases: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenParty: (() -> Unit)? = null,
    onOpenRoomMusic: (() -> Unit)? = null,
) {
    composable(LIBRARY_ROUTE) {
        BoomNavScreen(this, tab = true) {
            LibraryScreen(
                onOpenArtist = onOpenArtist,
                onOpenAlbum = { navController.openCollection("album", it) },
                onSeeAll = { kind ->
                    // Vai para a aba Biblioteca já na pílula escolhida (como tocar na aba).
                    CollectionsRequest.kind.value = kind
                    navController.navigateOnce(COLLECTIONS_ROUTE) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onEditTags = onEditTags,
                onEditTagsMany = onEditTagsMany,
                onOpenDiscover = onOpenDiscover,
                onOpenParty = onOpenParty,
                onOpenRoomMusic = onOpenRoomMusic,
                onOpenReleases = onOpenReleases,
                onOpenSettings = onOpenSettings,
            )
        }
    }

    composable(COLLECTIONS_ROUTE) {
        val context = LocalContext.current.applicationContext
        val viewModel = viewModel {
            val deezer = DeezerData.repository(context)
            CollectionsViewModel(
                library = LibraryData.repository(context),
                playlistRepository = PlaylistData.repository(context),
                searchArtistsOnline = deezer::searchArtists,
                remoteImage = deezer::image,
                artistPhoto = { name, sizePx -> deezer.artistPicture(name, sizePx) },
                artistLatestCover = { name, sizePx -> deezer.artistLatestCover(name, sizePx) },
                favoriteUris = FavoritesData.repository(context).favorites,
                player = PlayerConnection.controller(context),
                layout = CollectionsLayoutData.repository(context),
            )
        }
        BoomNavScreen(this, tab = true) {
            CollectionsScreen(
                viewModel = viewModel,
                onOpenGenre = { navController.openCollection("genre", it) },
                onOpenArtist = onOpenArtist,
                onOpenAlbum = { navController.openCollection("album", it) },
                onOpenPlaylist = { navController.openCollection("playlist", it.toString()) },
                onOpenFavorites = { navController.navigateToFavorites() },
                onOpenDiscover = onOpenDiscover,
                onOpenParty = onOpenParty,
                onOpenReleases = onOpenReleases,
                onOpenSettings = onOpenSettings,
            )
        }
    }

    val back: () -> Unit = { navController.popBackStackOnce() }
    listOf(GENRE_ROUTE, ALBUM_ROUTE, PLAYLIST_ROUTE, FAVORITES_ROUTE).forEach { route ->
        composable(route, arguments = listOf(navArgument(ARG_KEY) { type = NavType.StringType })) { entry ->
            val key = entry.arguments?.getString(ARG_KEY).orEmpty()
            val ref = when (route) {
                GENRE_ROUTE -> CollectionRef.Genre(key)
                ALBUM_ROUTE -> CollectionRef.Album(key)
                FAVORITES_ROUTE -> CollectionRef.Favorites
                else -> CollectionRef.Playlist(key.toLongOrNull() ?: -1)
            }
            val context = LocalContext.current.applicationContext
            val viewModel = viewModel(key = "$route:$key") {
                CollectionDetailViewModel(
                    ref = ref,
                    library = LibraryData.repository(context),
                    playlists = PlaylistData.repository(context),
                    player = PlayerConnection.controller(context),
                    favorites = FavoritesData.repository(context).favorites,
                )
            }
            BoomNavScreen(this) {
                CollectionDetailScreen(
                    viewModel = viewModel,
                    onBack = back,
                    onOpenArtist = onOpenArtist,
                    onEditTags = onEditTags,
                    onEditTagsMany = onEditTagsMany,
                    onOpenAlbum = if (route == ALBUM_ROUTE) null else { key -> navController.openCollection("album", key) },
                )
            }
        }
    }
}
