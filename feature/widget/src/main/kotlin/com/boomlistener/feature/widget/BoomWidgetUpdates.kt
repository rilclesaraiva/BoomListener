// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.glance.appwidget.updateAll
import com.boomlistener.core.player.PlayerConnection
import com.boomlistener.data.library.FavoritesData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Mantém o widget em dia enquanto o processo do app está vivo (o serviço de reprodução roda nele):
 * redesenha quando algo visível muda e, tocando, a cada poucos segundos para a barra andar.
 * Só liga se houver widget na tela, e desliga quando o último é removido.
 */
object BoomWidgetUpdates {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    /**
     * Pede que o widget que já está sendo desenhado leia o estado de novo. Pela documentação do Glance,
     * `update`/`updateAll` não reiniciam o `provideGlance` enquanto ele roda: quem está desenhado precisa
     * observar os dados dentro da composição.
     */
    internal val refresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Chamado ao abrir o app: só liga se a pessoa já tem o widget na tela inicial. */
    fun startIfWidgetsExist(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, BoomPlayerWidgetReceiver::class.java))
        if (ids.isNotEmpty()) start(context)
    }

    @Synchronized
    internal fun start(context: Context) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        job = scope.launch {
            val controller = PlayerConnection.controller(app)
            val favorites = FavoritesData.repository(app).favorites
            var lastKey: RefreshKey? = null
            var lastAt = 0L
            combine(controller.state, favorites) { state, favs -> state to favs }.collect { (state, favs) ->
                val item = state.item
                val key = RefreshKey(item?.uri, item?.title, item?.artist, state.isPlaying, state.shuffle, state.repeatMode, item != null && item.uri in favs)
                val now = SystemClock.elapsedRealtime()
                if (shouldRefresh(lastKey, key, lastAt, now)) {
                    lastKey = key
                    lastAt = now
                    refresh.tryEmit(Unit)
                    // Se não há desenho ativo, abre um novo (e estende o tempo do que está ativo).
                    runCatching { BoomPlayerWidget().updateAll(app) }
                }
            }
        }
    }

    @Synchronized
    internal fun stop() {
        job?.cancel()
        job = null
    }
}
