// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

/** O que, quando muda, pede um desenho novo do widget (a posição da música não aparece nele). */
internal data class RefreshKey(
    val uri: String?,
    val title: String?,
    val artist: String?,
    val isPlaying: Boolean,
    val shuffle: Boolean,
    val favorite: Boolean,
)

internal fun shouldRefresh(previous: RefreshKey?, current: RefreshKey): Boolean = previous != current

/** "Título – Artista", como o YT Music; sem artista, só o título. */
internal fun widgetLine(title: String, artist: String?): String =
    if (artist.isNullOrBlank()) title else "$title – $artist"
