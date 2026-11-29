// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.boomlistener.core.common.DiagnosticLog
import com.boomlistener.core.player.PlayerConnection
import com.boomlistener.data.library.FavoritesData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Os botões do widget: os mesmos comandos do player do app. O widget se redesenha sozinho com a mudança
 * de estado. As linhas de registro (só o nome do botão e se há música) são TEMPORÁRIAS, para provar se o
 * toque chega aqui; saem junto com o resto do diagnóstico antes de qualquer release.
 */
internal class PreviousAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        press(context, "anterior") { it.previous() }
}

internal class PlayPauseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        press(context, "tocar/pausar") { it.togglePlayPause() }
}

internal class NextAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        press(context, "próxima") { it.next() }
}

internal class ShuffleAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        press(context, "aleatório") { it.toggleShuffle() }
}

internal class FavoriteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        DiagnosticLog.log("widget", "toque: coração")
        BoomWidgetUpdates.start(context)
        val controller = PlayerConnection.controller(context)
        val item = controller.state.value.item
            ?: withTimeoutOrNull(1_500L) { controller.state.first { it.item != null } }?.item
            ?: return
        FavoritesData.repository(context).toggle(item.uri)
    }
}

private inline fun press(context: Context, name: String, command: (com.boomlistener.core.player.PlaybackController) -> Unit) {
    DiagnosticLog.log("widget", "toque: $name")
    try {
        BoomWidgetUpdates.start(context)
        val controller = PlayerConnection.controller(context)
        DiagnosticLog.log("widget", "$name: música=${controller.state.value.item != null} tocando=${controller.state.value.isPlaying}")
        command(controller)
    } catch (e: Exception) {
        DiagnosticLog.log("widget", "$name falhou: ${e.javaClass.simpleName}")
        throw e
    }
}
