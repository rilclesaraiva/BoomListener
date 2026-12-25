// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.common.ShareTarget
import com.boomlistener.core.designsystem.component.BoomPageTitle
import com.boomlistener.core.designsystem.component.BoomScreenScaffold
import com.boomlistener.core.designsystem.component.BoomSettingsItem
import com.boomlistener.core.designsystem.component.BoomSettingsPanel
import com.boomlistener.core.designsystem.component.BoomSettingsSection
import com.boomlistener.data.listenbrainz.ConnectResult
import com.boomlistener.data.listenbrainz.ListenBrainzData
import com.boomlistener.data.party.PartyPrefs
import androidx.compose.material3.Switch
import kotlinx.coroutines.launch
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ajustes → Compartilhar: o app favorito, escolhido entre os que recebem
 * links ou pelo nome do pacote. Ele vira "Compartilhar com…" nos menus.
 */
@Composable
internal fun ShareSettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val favorite by ShareTarget.favorite(context).collectAsStateWithLifecycle()
    val apps = remember { ShareTarget.candidates(context) }
    var typed by remember { mutableStateOf("") }
    var notFound by remember { mutableStateOf(false) }

    BoomScreenScaffold(
        title = stringResource(R.string.feature_settings_share),
        onBack = onBack,
        modifier = modifier,
        // Sem barra presa na tela: o título é o topo da página.
        topBar = {},
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item(key = "pageTitle") {
                BoomPageTitle(stringResource(R.string.feature_settings_share), hasBack = true, large = true)
            }
            item(key = "hint") {
                Text(
                    stringResource(R.string.feature_settings_share_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            item(key = "party") { PartySection() }
            item(key = "listenbrainz") { ListenBrainzSection() }
            item(key = "package") {
                BoomSettingsSection(title = stringResource(R.string.feature_settings_share_by_package)) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = typed,
                                    onValueChange = {
                                        typed = it.trim()
                                        notFound = false
                                    },
                                    singleLine = true,
                                    isError = notFound,
                                    placeholder = { Text("com.example.app") },
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                FilledTonalButton(
                                    enabled = typed.isNotBlank(),
                                    onClick = { notFound = !ShareTarget.setFavorite(context, typed) },
                                ) { Text(stringResource(R.string.feature_settings_share_use)) }
                            }
                            if (notFound) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.feature_settings_share_not_found),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
            item(key = "apps") {
                val density = LocalDensity.current
                val iconPx = with(density) { 44.dp.roundToPx() }
                BoomSettingsSection(title = null) {
                    BoomSettingsPanel(
                        title = stringResource(R.string.feature_settings_share_apps),
                        summary = favorite?.label ?: stringResource(R.string.feature_settings_share_none),
                    ) {
                        BoomSettingsItem(
                            icon = null,
                            title = stringResource(R.string.feature_settings_share_none),
                            onClick = { ShareTarget.setFavorite(context, null) },
                            trailing = { RadioButton(selected = favorite == null, onClick = { ShareTarget.setFavorite(context, null) }) },
                        )
                        apps.forEach { app ->
                            val icon by produceState<ImageBitmap?>(null, app.packageName, iconPx) {
                                value = withContext(Dispatchers.Default) { ShareTarget.icon(context, app.packageName, iconPx) }?.asImageBitmap()
                            }
                            BoomSettingsItem(
                                icon = null,
                                image = icon,
                                title = app.label,
                                subtitle = app.packageName,
                                onClick = { ShareTarget.setFavorite(context, app.packageName) },
                                trailing = {
                                    RadioButton(
                                        selected = favorite?.packageName == app.packageName,
                                        onClick = { ShareTarget.setFavorite(context, app.packageName) },
                                    )
                                },
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** Ouvir junto: o nome que os outros veem na sala e se quem tem o código entra sozinho. */
@Composable
private fun PartySection() {
    val context = LocalContext.current.applicationContext
    val savedName by PartyPrefs.name(context).collectAsStateWithLifecycle()
    val autoAccept by PartyPrefs.autoAccept(context).collectAsStateWithLifecycle()
    var name by remember(savedName) { mutableStateOf(savedName) }

    BoomSettingsSection(title = stringResource(R.string.feature_settings_party_section)) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.feature_settings_party_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it.take(PartyPrefs.MAX_NAME)
                        PartyPrefs.setName(context, name.trim())
                    },
                    singleLine = true,
                    label = { Text(stringResource(R.string.feature_settings_party_name)) },
                    supportingText = { Text(stringResource(R.string.feature_settings_party_name_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        BoomSettingsItem(
            icon = null,
            title = stringResource(R.string.feature_settings_party_auto_accept),
            subtitle = stringResource(R.string.feature_settings_party_auto_accept_summary),
            onClick = { PartyPrefs.setAutoAccept(context, !autoAccept) },
            trailing = { Switch(checked = autoAccept, onCheckedChange = { PartyPrefs.setAutoAccept(context, it) }) },
        )
    }
}

/** Ligar o envio opcional ao ListenBrainz: cola o token, verifica e só então conecta (desligado até a pessoa fazer isso). */
@Composable
private fun ListenBrainzSection() {
    val context = LocalContext.current.applicationContext
    val repository = remember { ListenBrainzData.repository(context) }
    val account by repository.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    // Nome da conta quando o token passou na verificação (null = ainda não verificado, ou o texto mudou depois).
    var verifiedUser by remember { mutableStateOf<String?>(null) }

    BoomSettingsSection(title = stringResource(R.string.feature_settings_lb_section)) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.feature_settings_lb_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                val connected = account
                if (connected != null) {
                    Text(
                        if (connected.userName.isNotBlank()) {
                            stringResource(R.string.feature_settings_lb_connected, connected.userName)
                        } else {
                            stringResource(R.string.feature_settings_lb_connected_unknown)
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { repository.disconnect() }) {
                        Text(stringResource(R.string.feature_settings_lb_disconnect))
                    }
                } else {
                    OutlinedTextField(
                        value = token,
                        onValueChange = {
                            token = it.trim()
                            error = null
                            verifiedUser = null
                        },
                        singleLine = true,
                        isError = error != null,
                        label = { Text(stringResource(R.string.feature_settings_lb_token)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    verifiedUser?.let { user ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (user.isNotBlank()) {
                                stringResource(R.string.feature_settings_lb_valid, user)
                            } else {
                                stringResource(R.string.feature_settings_lb_valid_unknown)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            // Só abre a página de ajustes da conta no navegador (o token é copiado de lá).
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://listenbrainz.org/settings/"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }
                        },
                    ) { Text(stringResource(R.string.feature_settings_lb_get_token)) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(
                            enabled = token.isNotBlank() && !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    when (val result = repository.verify(token)) {
                                        is ConnectResult.Connected -> {
                                            error = null
                                            verifiedUser = result.userName
                                        }
                                        ConnectResult.InvalidToken -> {
                                            verifiedUser = null
                                            error = R.string.feature_settings_lb_invalid
                                        }
                                        ConnectResult.NoConnection -> {
                                            verifiedUser = null
                                            error = R.string.feature_settings_lb_no_connection
                                        }
                                    }
                                    busy = false
                                }
                            },
                        ) { Text(stringResource(R.string.feature_settings_lb_verify)) }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            // Só conecta o que já passou na verificação.
                            enabled = verifiedUser != null && !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    when (repository.connect(token)) {
                                        is ConnectResult.Connected -> {
                                            token = ""
                                            error = null
                                            verifiedUser = null
                                        }
                                        ConnectResult.InvalidToken -> {
                                            verifiedUser = null
                                            error = R.string.feature_settings_lb_invalid
                                        }
                                        ConnectResult.NoConnection -> error = R.string.feature_settings_lb_no_connection
                                    }
                                    busy = false
                                }
                            },
                        ) { Text(stringResource(R.string.feature_settings_lb_connect)) }
                    }
                }
            }
        }
    }
}
