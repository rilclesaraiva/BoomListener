// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.settings

import com.boomlistener.core.common.DiagnosticLog
import android.widget.Toast
import kotlinx.coroutines.launch
import android.content.Intent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.common.OfflineMode
import com.boomlistener.data.wellbeing.WrappedAlertsData
import com.boomlistener.core.designsystem.component.BoomPageTitle
import com.boomlistener.core.designsystem.component.BoomScreenScaffold
import com.boomlistener.core.designsystem.component.BoomSettingsItem
import com.boomlistener.core.designsystem.component.BoomSettingsSection
import com.boomlistener.core.player.PlaybackSettingsData

/**
 * Ajustes → Sistema: como o app usa a internet (modo offline), as
 * atualizações do app, o que ele
 * faz em segundo plano (fechar de vez ao tirar dos apps recentes) e o backup
 * dos seus dados.
 */
@Composable
internal fun SystemSettingsScreen(onBack: () -> Unit, onTestReleaseAlert: suspend (Int) -> Int, modifier: Modifier = Modifier) {
    val host = LocalContext.current
    val context = host.applicationContext
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var testIndex by remember { mutableStateOf(0) }
    val playback = remember { PlaybackSettingsData.get(context) }
    val prefs by playback.prefs.collectAsStateWithLifecycle()
    val offline by OfflineMode.enabled.collectAsStateWithLifecycle()

    BoomScreenScaffold(
        title = stringResource(R.string.feature_settings_system),
        onBack = onBack,
        modifier = modifier,
        // Sem barra presa na tela: o título é o topo da página.
        topBar = {},
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item(key = "pageTitle") {
                BoomPageTitle(stringResource(R.string.feature_settings_system), hasBack = true, large = true)
            }
            item(key = "internet") {
                BoomSettingsSection(title = stringResource(R.string.feature_settings_system_internet)) {
                    // Modo 100% offline: nada vai para a internet (só a verificação de atualizações).
                    BoomSettingsItem(
                        icon = null,
                        title = stringResource(R.string.feature_settings_offline),
                        subtitle = stringResource(R.string.feature_settings_offline_summary),
                        onClick = { OfflineMode.set(context, !offline) },
                        trailing = { Switch(checked = offline, onCheckedChange = { OfflineMode.set(context, it) }) },
                    )
                }
            }
            item(key = "updates") { UpdatesSettingsSection() }
            item(key = "notifications") {
                val wrappedAlerts = remember { WrappedAlertsData.repository(context) }
                val wrappedOn by wrappedAlerts.enabled.collectAsStateWithLifecycle()
                BoomSettingsSection(title = stringResource(R.string.feature_settings_system_notifications)) {
                    // Aviso de fim de ano do Wrapped: só sai se as notificações já estiverem permitidas (nunca pede a permissão).
                    BoomSettingsItem(
                        icon = null,
                        title = stringResource(R.string.feature_settings_wrapped_alert),
                        subtitle = stringResource(R.string.feature_settings_wrapped_alert_summary),
                        onClick = { wrappedAlerts.setEnabled(!wrappedOn) },
                        trailing = { Switch(checked = wrappedOn, onCheckedChange = wrappedAlerts::setEnabled) },
                    )
                }
            }
            item(key = "background") {
                BoomSettingsSection(title = stringResource(R.string.feature_settings_system_background)) {
                    // Tirar dos recentes encerra a música e o app (desligado: continua tocando).
                    BoomSettingsItem(
                        icon = null,
                        title = stringResource(R.string.feature_settings_stop_on_swipe),
                        subtitle = stringResource(R.string.feature_settings_stop_on_swipe_summary),
                        onClick = { playback.setStopOnTaskRemoved(!prefs.stopOnTaskRemoved) },
                        trailing = { Switch(checked = prefs.stopOnTaskRemoved, onCheckedChange = playback::setStopOnTaskRemoved) },
                    )
                }
            }
            item(key = "data") {
                BoomSettingsSection(title = stringResource(R.string.feature_settings_system_data)) {
                    // Backup dos dados do app num arquivo (e restaurar, inclusive num celular novo).
                    BackupPanel()
                }
            }
            item(key = "diagnostic") {
                val logOn by DiagnosticLog.enabled.collectAsStateWithLifecycle()
                BoomSettingsSection(title = stringResource(R.string.feature_settings_system_diagnostic)) {
                    // TEMPORÁRIO: para achar um bug difícil de reproduzir; só sai se a pessoa compartilhar.
                    BoomSettingsItem(
                        icon = null,
                        title = stringResource(R.string.feature_settings_diagnostic_log),
                        subtitle = stringResource(R.string.feature_settings_diagnostic_log_summary),
                        onClick = { DiagnosticLog.set(context, !logOn) },
                        trailing = { Switch(checked = logOn, onCheckedChange = { DiagnosticLog.set(context, it) }) },
                    )
                    BoomSettingsItem(
                        icon = null,
                        title = stringResource(R.string.feature_settings_diagnostic_share),
                        onClick = {
                            val text = DiagnosticLog.read()
                            if (text.isBlank()) {
                                Toast.makeText(context, R.string.feature_settings_diagnostic_empty, Toast.LENGTH_SHORT).show()
                            } else {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                                host.startActivity(Intent.createChooser(send, null))
                            }
                        },
                    )
                    BoomSettingsItem(
                        icon = null,
                        title = stringResource(R.string.feature_settings_diagnostic_test_release),
                        subtitle = stringResource(R.string.feature_settings_diagnostic_test_release_summary),
                        onClick = {
                            val index = testIndex++
                            scope.launch {
                                val message = when (onTestReleaseAlert(index)) {
                                    0 -> R.string.feature_settings_diagnostic_test_release_sent
                                    1 -> R.string.feature_settings_diagnostic_test_release_none
                                    2 -> R.string.feature_settings_diagnostic_test_release_permission
                                    else -> R.string.feature_settings_diagnostic_test_release_failed
                                }
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                    BoomSettingsItem(
                        icon = null,
                        title = stringResource(R.string.feature_settings_diagnostic_clear),
                        onClick = {
                            DiagnosticLog.clear()
                            Toast.makeText(context, R.string.feature_settings_diagnostic_cleared, Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
