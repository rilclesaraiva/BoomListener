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
    val secondaryText: Int,
    val accent: Int,
    val onAccent: Int,
    val track: Int,
    val dimIcon: Int,
)

internal fun withAlpha(color: Int, alpha: Float): Int = ColorUtils.setAlphaComponent(color, (alpha * 255).toInt().coerceIn(0, 255))

/** Como o YT Music: o fundo vem da capa, escurecido; o destaque é a cor viva dela. */
internal fun paletteFromCover(cover: Bitmap): WidgetPalette? {
    val palette = Palette.from(cover).maximumColorCount(16).generate()
    val base = palette.getDarkMutedColor(palette.getMutedColor(palette.getDominantColor(0)))
    if (base == 0) return null
    var background = base
    if (ColorUtils.calculateLuminance(background) > 0.2) background = ColorUtils.blendARGB(background, Color.BLACK, 0.45f)
    val text = ColorUtils.blendARGB(Color.WHITE, background, 0.1f)
    var accent = palette.getVibrantColor(palette.getLightVibrantColor(text))
    if (ColorUtils.calculateContrast(accent, background) < 3.0) accent = ColorUtils.blendARGB(accent, Color.WHITE, 0.5f)
    val onAccent = if (ColorUtils.calculateLuminance(accent) > 0.5) ColorUtils.blendARGB(Color.BLACK, background, 0.5f) else Color.WHITE
    return WidgetPalette(background, text, withAlpha(text, 0.7f), accent, onAccent, withAlpha(text, 0.25f), withAlpha(text, 0.5f))
}

/** Desenha um ícone do app (os mesmos `BoomIcons`) numa imagem quadrada da cor pedida. */
internal fun ImageVector.toBitmap(sizePx: Int, color: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(sizePx / viewportWidth, sizePx / viewportHeight)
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

/** A barra de progresso do player (reta, com vão em volta da bolinha), na largura que o widget tem. */
internal fun drawProgressBar(widthPx: Int, heightPx: Int, density: Float, fraction: Float, palette: WidgetPalette): Bitmap {
    val bitmap = Bitmap.createBitmap(widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val g = barGeometry(widthPx / density, fraction)
    val cy = heightPx / 2f
    fun px(dp: Float) = dp * density
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    g.playedEnd?.let {
        paint.color = palette.accent
        paint.strokeWidth = px(BarDims.PLAYED_STROKE)
        canvas.drawLine(px(g.start), cy, px(it), cy, paint)
    }
    g.restStart?.let {
        paint.color = palette.track
        paint.strokeWidth = px(BarDims.TRACK_STROKE)
        canvas.drawLine(px(it), cy, px(g.end - BarDims.DOT_RADIUS * 2), cy, paint)
    }
    paint.style = Paint.Style.FILL
    if (g.dotAlpha > 0f) {
        paint.color = withAlpha(palette.accent, g.dotAlpha)
        canvas.drawCircle(px(g.end), cy, px(BarDims.DOT_RADIUS), paint)
    }
    paint.color = palette.accent
    canvas.drawCircle(px(g.thumbX), cy, px(BarDims.THUMB_RADIUS), paint)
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
