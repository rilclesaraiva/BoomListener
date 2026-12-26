// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.artist

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.boomlistener.core.designsystem.component.BoomQueueSwipe
import com.boomlistener.core.designsystem.component.BoomSwipeActions
import com.boomlistener.core.designsystem.component.LocalQueueAppendOnly
import com.boomlistener.core.designsystem.component.rememberQueueSwipeAction
import com.boomlistener.core.model.Track
import com.boomlistener.core.player.PlayerConnection

/**
 * Deslizar a música para a direita: "tocar a seguir" (ou, numa sala em que a pessoa não reordena, "adicionar à fila"),
 * com aviso para desfazer. Só para músicas da biblioteca desta pessoa em listas verticais; desligado com a seleção aberta.
 */
@Composable
internal fun TrackSwipe(track: Track, enabled: Boolean = true, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val controller = remember { PlayerConnection.controller(context) }
    val appendOnly = LocalQueueAppendOnly.current
    val action = rememberQueueSwipeAction(
        kind = if (appendOnly) BoomQueueSwipe.AddToQueue else BoomQueueSwipe.PlayNext,
        onTriggered = { if (appendOnly) controller.addToQueueEnd(track) else controller.queueNext(track) },
        onUndo = { controller.undoQueueChange() },
    )
    BoomSwipeActions(containerColor = MaterialTheme.colorScheme.surface, enabled = enabled, startToEnd = action, content = content)
}
