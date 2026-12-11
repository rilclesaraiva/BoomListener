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
        val viewModel = viewModel { DiscoverViewModel(DeezerData.repository(context)) }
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
