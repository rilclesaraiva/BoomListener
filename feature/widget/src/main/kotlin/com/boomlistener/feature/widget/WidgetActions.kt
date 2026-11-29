// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.boomlistener.core.player.PlayerConnection
import com.boomlistener.data.library.FavoritesData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Os botões do widget: os mesmos comandos do player do app. O widget se redesenha sozinho com a mudança de estado. */
internal class PlayPauseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        BoomWidgetUpdates.start(context)
        PlayerConnection.controller(context).togglePlayPause()
    }
}

internal class ShuffleAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        BoomWidgetUpdates.start(context)
        PlayerConnection.controller(context).toggleShuffle()
    }
}

internal class RepeatAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        BoomWidgetUpdates.start(context)
        PlayerConnection.controller(context).cycleRepeatMode()
    }
}

internal class FavoriteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        BoomWidgetUpdates.start(context)
        val controller = PlayerConnection.controller(context)
        val item = controller.state.value.item
            ?: withTimeoutOrNull(1_500L) { controller.state.first { it.item != null } }?.item
            ?: return
        FavoritesData.repository(context).toggle(item.uri)
    }
}
