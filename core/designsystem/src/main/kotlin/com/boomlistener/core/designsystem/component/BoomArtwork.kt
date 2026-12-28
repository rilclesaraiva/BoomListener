// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Tamanho padrão da capa nas listas. */
val BoomListArtworkSize: Dp = 52.dp

/**
 * Capa de música ou álbum. Sem imagem, mostra a inicial do [fallbackText]
 * sobre a cor de destaque do tema.
 *
 * @param fallbackIcon sem imagem, mostra o ícone de música em vez da inicial.
 * @param size tamanho fixo; null para o tamanho vir do [modifier] (tela cheia).
 * @param loading a capa ainda está chegando: mostra só a cor de fundo, sem a inicial (que seria a de uma música sem capa).
 */
@Composable
fun BoomArtwork(
    image: ImageBitmap?,
    fallbackText: String,
    modifier: Modifier = Modifier,
    size: Dp? = BoomListArtworkSize,
    fallbackIcon: Boolean = false,
    loading: Boolean = false,
) {
    val sized = if (size != null) modifier.size(size) else modifier
    // Capas grandes ganham cantos maiores, como no resto do Material 3.
    val shape = if (size == null || size > 96.dp) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.medium
    val shaped = sized.clip(shape)
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = shaped,
        )
    } else {
        Box(
            modifier = shaped.background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                // Só o fundo: a inicial só aparece quando se sabe que não há capa.
            } else if (fallbackIcon) {
                Icon(
                    BoomIcons.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxSize(0.5f),
                )
            } else {
                Text(
                    text = fallbackText.trim().firstOrNull()?.uppercase() ?: "♪",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}
