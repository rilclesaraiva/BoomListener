// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.party

import android.os.Build
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.boomlistener.core.common.navigateOnce
import com.boomlistener.core.designsystem.component.BoomNavScreen
import com.boomlistener.data.party.PartyData

const val PARTY_ROUTE = "party"

fun NavController.navigateToParty() = navigateOnce(PARTY_ROUTE) { launchSingleTop = true }

fun NavGraphBuilder.partyScreen(onBack: () -> Unit) {
    composable(PARTY_ROUTE) {
        val context = LocalContext.current.applicationContext
        val viewModel = viewModel { PartyViewModel(PartyData.room(context), defaultName = Build.MODEL.orEmpty()) }
        BoomNavScreen(this) {
            PartyScreen(viewModel = viewModel, onBack = onBack)
        }
    }
}
