// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.sp

private val AvatarFamilies = listOf(
    BoomAccent.Blue, BoomAccent.Green, BoomAccent.Orange, BoomAccent.Purple, BoomAccent.Pink, BoomAccent.Teal, BoomAccent.Yellow,
)

/** A família de cor de uma pessoa: sempre a mesma para o mesmo nome. */
fun boomAvatarAccent(name: String): BoomAccent = AvatarFamilies[(name.hashCode() and Int.MAX_VALUE) % AvatarFamilies.size]

/**
 * Bolinha de uma pessoa: a inicial do nome sobre uma cor só dela (ou a foto de perfil, quando a pessoa tem).
 */
@Composable
fun BoomAvatar(name: String, modifier: Modifier = Modifier, size: Dp = 20.dp, photo: ImageBitmap? = null) {
    val (container, content) = boomAvatarAccent(name).colors()
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) {
        if (photo != null) {
            Image(bitmap = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
            return@Box
        }
        Text(
            text = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = (size.value * 0.5f).sp),
            color = content,
        )
    }
}
