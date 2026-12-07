// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

import android.Manifest
import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.boomlistener.core.designsystem.component.rememberKeyboardDismisser
import com.boomlistener.core.player.PlayerConnection
import com.boomlistener.data.library.DeleteResult
import com.boomlistener.data.library.LibraryData
import kotlinx.coroutines.launch

/**
 * "Apagar do aparelho" para as cópias marcadas: no Android 11+ o próprio sistema confirma; antes disso
 * o app pergunta pela permissão. Apagada, a música sai também da fila do player e [onDeleted] avisa a tela.
 * Devolve a função que começa a apagar.
 */
@Composable
internal fun rememberSongsDeleter(onDeleted: (List<String>) -> Unit): (List<String>) -> Unit {
    val context = LocalContext.current
    val library = remember { LibraryData.repository(context.applicationContext) }
    val currentOnDeleted by rememberUpdatedState(onDeleted)
    val done: (List<String>) -> Unit = { uris ->
        val player = PlayerConnection.controller(context.applicationContext)
        uris.forEach { player.removeUri(it) }
        currentOnDeleted(uris)
    }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<List<String>?>(null) }
    var retry by remember { mutableStateOf(false) }
    val failedText = stringResource(R.string.feature_tageditor_delete_failed)

    val systemConfirm = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val uris = pending
        if (result.resultCode == Activity.RESULT_OK && uris != null) {
            // Android 10: a pessoa liberou; agora apaga de verdade. Android 11+: já apagou.
            if (retry) {
                retry = false
                scope.launch {
                    if (library.delete(uris) == DeleteResult.Done) done(uris)
                    else Toast.makeText(context, failedText, Toast.LENGTH_SHORT).show()
                }
            } else {
                done(uris)
            }
        }
        pending = null
    }
    var askPermission by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val uris = pending
        if (granted && uris != null) {
            scope.launch {
                if (library.delete(uris) == DeleteResult.Done) done(uris)
                else Toast.makeText(context, failedText, Toast.LENGTH_SHORT).show()
            }
        }
        pending = null
    }
    LaunchedEffect(askPermission) {
        if (askPermission) {
            askPermission = false
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    val dismissKeyboard = rememberKeyboardDismisser()
    return { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                dismissKeyboard()
                when (val result = library.delete(uris)) {
                    DeleteResult.Done -> done(uris)
                    is DeleteResult.NeedsConfirmation -> {
                        pending = uris
                        retry = result.retryAfter
                        systemConfirm.launch(IntentSenderRequest.Builder(result.intentSender).build())
                    }
                    DeleteResult.NeedsPermission -> {
                        pending = uris
                        askPermission = true
                    }
                    DeleteResult.Failed -> Toast.makeText(context, failedText, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
