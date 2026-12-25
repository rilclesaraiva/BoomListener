// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import com.boomlistener.feature.profile.WrappedNotification
import com.boomlistener.feature.releases.ReleaseAlerts
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.datastore.PreferencesData
import com.boomlistener.core.datastore.UserPreferences
import com.boomlistener.core.designsystem.component.BoomStatusBarScrim
import com.boomlistener.core.designsystem.theme.BoomTheme
import com.boomlistener.data.party.parseRoomInvite

/** Pedidos vindos de fora da tela (ex.: tocar no aviso de lançamento). */
internal object AppRequests {
    val openReleases = MutableStateFlow(false)
    val openWrapped = MutableStateFlow(false)

    /** Código de um link ou QR de convite da party aberto fora do app. */
    val partyInvite = MutableStateFlow<String?>(null)
}

/** Menor largura (dp) a partir da qual a tela é de tablet (a mesma divisa do Android). */
private const val PHONE_MAX_WIDTH_DP = 600

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Celular fica sempre em pé (o layout é o do retrato). Tablet e
        // dobrável aberto giram à vontade; dobrar ou abrir recria a tela e
        // isto é decidido de novo.
        requestedOrientation = if (resources.configuration.smallestScreenWidthDp < PHONE_MAX_WIDTH_DP) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (savedInstanceState == null) handle(intent)
        val preferences = PreferencesData.repository(applicationContext).preferences
        setContent {
            val prefs by preferences.collectAsStateWithLifecycle(initialValue = UserPreferences())
            BoomTheme(themeMode = prefs.themeMode, dynamicColor = prefs.dynamicColor) {
                androidx.compose.foundation.layout.Box {
                    BoomListenerApp()
                    // Por cima de tudo: escurece de leve a barra de status (o conteúdo passa por trás dela).
                    BoomStatusBarScrim(Modifier.align(androidx.compose.ui.Alignment.TopStart))
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.getBooleanExtra(ReleaseAlerts.EXTRA_OPEN_RELEASES, false) == true) {
            AppRequests.openReleases.value = true
            intent.removeExtra(ReleaseAlerts.EXTRA_OPEN_RELEASES)
        }
        parseRoomInvite(intent?.dataString)?.let { code ->
            AppRequests.partyInvite.value = code
            intent?.data = null // o mesmo link não vale duas vezes (ex.: ao girar a tela)
        }
        if (intent?.getBooleanExtra(WrappedNotification.EXTRA_OPEN_WRAPPED, false) == true) {
            AppRequests.openWrapped.value = true
            intent.removeExtra(WrappedNotification.EXTRA_OPEN_WRAPPED)
        }
    }
}
