// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette

/** Cores do widget já resolvidas (o Glance e o Canvas usam inteiros ARGB). */
internal data class WidgetPalette(
    val background: Int,
    val primaryText: Int,
    val dimIcon: Int,
)

internal fun withAlpha(color: Int, alpha: Float): Int = ColorUtils.setAlphaComponent(color, (alpha * 255).toInt().coerceIn(0, 255))

/** Como o YT Music: o fundo vem da capa, escurecido; texto e botões numa cor clara da mesma família. */
internal fun paletteFromCover(cover: Bitmap): WidgetPalette? {
    val palette = Palette.from(cover).maximumColorCount(16).generate()
    val base = palette.getDarkMutedColor(palette.getMutedColor(palette.getDominantColor(0)))
    if (base == 0) return null
    var background = base
    if (ColorUtils.calculateLuminance(background) > 0.2) background = ColorUtils.blendARGB(background, Color.BLACK, 0.45f)
    val text = ColorUtils.blendARGB(Color.WHITE, background, 0.1f)
    return WidgetPalette(background, text, withAlpha(text, 0.5f))
}

/** Desenha um ícone do app (os mesmos `BoomIcons`) numa imagem quadrada da cor pedida (preenchendo [fill] dela). */
internal fun ImageVector.toBitmap(sizePx: Int, color: Int, fill: Float = 1f): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    // [fill] < 1 desenha o ícone menor, centralizado na mesma imagem (o espaço de toque não muda).
    canvas.translate(sizePx * (1f - fill) / 2f, sizePx * (1f - fill) / 2f)
    canvas.scale(sizePx * fill / viewportWidth, sizePx * fill / viewportHeight)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }
    fun draw(node: VectorNode) {
        when (node) {
            is VectorGroup -> node.forEach(::draw)
            is VectorPath -> {
                val path = node.pathData.toPath()
                path.fillType = node.pathFillType
                canvas.drawPath(path.asAndroidPath(), paint)
            }
        }
    }
    root.forEach(::draw)
    return bitmap
}

/** A capa quadrada, com os cantos da esquerda arredondados (o widget tem cantos redondos). */
internal fun roundedLeftCover(cover: Bitmap, sizePx: Int, radiusPx: Float): Bitmap {
    val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val clip = AndroidPath().apply {
        addRoundRect(
            RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()),
            floatArrayOf(radiusPx, radiusPx, 0f, 0f, 0f, 0f, radiusPx, radiusPx),
            AndroidPath.Direction.CW,
        )
    }
    canvas.clipPath(clip)
    // Recorte central quadrado, caso a capa não seja quadrada.
    val side = minOf(cover.width, cover.height)
    val src = android.graphics.Rect((cover.width - side) / 2, (cover.height - side) / 2, (cover.width + side) / 2, (cover.height + side) / 2)
    canvas.drawBitmap(cover, src, RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
    return out
}
