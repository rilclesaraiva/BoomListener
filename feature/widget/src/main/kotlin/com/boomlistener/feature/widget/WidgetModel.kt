// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import android.content.Context
import android.graphics.Bitmap
import com.boomlistener.core.player.NowPlayingItem
import com.boomlistener.core.player.PlayerConnection
import com.boomlistener.core.player.RepeatMode
import com.boomlistener.data.library.FavoritesData
import com.boomlistener.data.library.LibraryData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Tudo o que o widget mostra, lido de uma vez só (o Glance desenha a partir disto). */
internal data class WidgetModel(
    val item: NowPlayingItem?,
    val isPlaying: Boolean,
    val shuffle: Boolean,
    val repeat: RepeatMode,
    val fraction: Float,
    val favorite: Boolean,
    val cover: Bitmap?,
    val palette: WidgetPalette?,
)

internal object WidgetModelLoader {
    private const val COVER_PX = 256
    private const val CONNECT_WAIT_MS = 1_500L

    // A capa (e as cores dela) da última música: a barra se redesenha a cada poucos segundos.
    private data class CoverCache(val uri: String, val cover: Bitmap?, val palette: WidgetPalette?)

    @Volatile
    private var cache: CoverCache? = null

    suspend fun load(context: Context): WidgetModel {
        val controller = PlayerConnection.controller(context)
        // Processo recém-aberto (o widget pode chamar antes do app): espera a conexão com o player.
        val state = withTimeoutOrNull(CONNECT_WAIT_MS) { controller.state.first { it.item != null } } ?: controller.state.value
        val item = state.item
        val favorites = FavoritesData.repository(context).favorites.value
        var cover: Bitmap? = null
        var palette: WidgetPalette? = null
        if (item != null) {
            val cached = cache?.takeIf { it.uri == item.uri }
            if (cached != null) {
                cover = cached.cover
                palette = cached.palette
            } else {
                cover = runCatching { LibraryData.repository(context).loadArtwork(item.uri, COVER_PX) }.getOrNull()
                palette = cover?.let { runCatching { paletteFromCover(it) }.getOrNull() }
                cache = CoverCache(item.uri, cover, palette)
            }
        }
        return WidgetModel(
            item = item,
            isPlaying = state.isPlaying,
            shuffle = state.shuffle,
            repeat = state.repeatMode,
            fraction = progressFraction(state.positionMs, state.durationMs),
            favorite = item != null && item.uri in favorites,
            cover = cover,
            palette = palette,
        )
    }
}
