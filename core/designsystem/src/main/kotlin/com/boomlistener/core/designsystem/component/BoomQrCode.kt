// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Folga branca em volta do código, em módulos (a norma pede 4). */
private const val QUIET_MODULES = 4

/**
 * Desenha uma matriz de QR Code (`true` = módulo escuro). Fica sempre preto
 * sobre branco, em qualquer tema: o leitor de outro celular precisa desse
 * contraste, então não segue as cores do tema.
 */
@Composable
fun BoomQrCode(matrix: Array<BooleanArray>, description: String, modifier: Modifier = Modifier) {
    val size = matrix.size
    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .semantics { contentDescription = description },
    ) {
        drawRect(Color.White)
        val cell = this.size.width / (size + 2 * QUIET_MODULES)
        for (r in 0 until size) for (c in 0 until size) {
            if (matrix[r][c]) {
                drawRect(
                    Color.Black,
                    topLeft = Offset((c + QUIET_MODULES) * cell, (r + QUIET_MODULES) * cell),
                    size = Size(cell + 0.5f, cell + 0.5f), // sobreposição mínima: sem frestas entre módulos
                )
            }
        }
    }
}
