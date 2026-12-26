// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import android.util.LruCache
import androidx.compose.runtime.Composable
import com.boomlistener.core.designsystem.component.rememberArtworkColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.boomlistener.core.player.PlayerConnection
import com.boomlistener.data.library.LibraryData
import com.boomlistener.data.lyrics.LyricsData
import com.boomlistener.core.player.PlaybackSettingsData
import com.boomlistener.data.tags.TagsData
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun nowPlayingViewModel(): NowPlayingViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel {
        NowPlayingViewModel(
            PlayerConnection.controller(context),
            LibraryData.repository(context),
            LyricsData.repository(context),
            embeddedLyrics = TagsData.repository(context)::readLyrics,
            onlineLyricsFirst = { PlaybackSettingsData.get(context).prefs.value.lyricsOnlineFirst },
        )
    }
}

/** Capa da música [uri] em ~[sizePx], carregada fora da thread da tela. */
@Composable
internal fun rememberArtwork(viewModel: NowPlayingViewModel, uri: String?, sizePx: Int): ImageBitmap? {
    // Muda quando alguma tag foi editada: a capa é lida de novo.
    // Capa de música da sala: refaz quando chega capa nova. Música desta biblioteca: só quando tags mudam (cada capa
    // que chegava da sala trocava a chave de todas e a capa da música atual era carregada de novo, piscando).
    val roomVersion by viewModel.libraryVersion.collectAsStateWithLifecycle()
    val tagsVersion by viewModel.tagsVersion.collectAsStateWithLifecycle()
    // Música da sala: a chave muda só quando a capa dela chega (roomVersion só faz recompor); as outras capas que chegam
    // não mexem nela.
    val version = if (uri?.startsWith("party:") == true) { roomVersion; com.boomlistener.core.common.RoomArtwork.stamp(uri) } else tagsVersion
    val cacheKey = "$uri|$sizePx|$version"
    // Capa já vista começa pronta (da memória), sem passar pela inicial: ao
    // trocar a fila (ex.: aleatório), o carrossel monta a página de novo e a
    // letra inicial piscava por um instante antes da capa carregar.
    val artwork by produceState<ImageBitmap?>(initialValue = uri?.let { ArtworkMemory.get(cacheKey) }, uri, sizePx, version) {
        val cached = uri?.let { ArtworkMemory.get(cacheKey) }
        value = cached ?: uri?.let { viewModel.artwork(it, sizePx)?.asImageBitmap() }?.also { ArtworkMemory.put(cacheKey, it) }
        // TEMPORÁRIO (sai antes de qualquer release): por que a capa da música atual some ao apertar Mix na sala.
        if (cached == null) com.boomlistener.core.common.DiagnosticLog.log("capa", "carregou ${uri?.takeLast(20)} tam=$sizePx versão=$version -> ${if (value == null) "SEM CAPA" else "ok"}")
    }
    return artwork
}

/** As últimas capas mostradas no player e no mini player (até ~24 MB). */
private object ArtworkMemory : LruCache<String, ImageBitmap>(24 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap): Int = (value.width * value.height * 4 / 1024).coerceAtLeast(1)
}

/**
 * Cor da capa que tinge o mini player, o player aberto e o cartão que cresce
 * entre os dois. Sempre tirada da mesma capa pequena, para os três baterem.
 */
@Composable
internal fun rememberPlayerTint(viewModel: NowPlayingViewModel, uri: String?): Color? {
    val sizePx = with(LocalDensity.current) { TintSampleSize.roundToPx() }
    return rememberArtworkColor(rememberArtwork(viewModel, uri, sizePx))
}

private val TintSampleSize = 48.dp
