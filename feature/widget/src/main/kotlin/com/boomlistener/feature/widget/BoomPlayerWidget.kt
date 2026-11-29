// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.graphics.vector.ImageVector
import com.boomlistener.core.designsystem.component.BoomIcons
import com.boomlistener.core.player.RepeatMode

/**
 * Widget de tela inicial, 4×1: capa quadrada, título e artista, aleatório, tocar/pausar, repetir e coração,
 * e a barra de progresso do player (reta, com vão em volta da bolinha). Fundo e destaque vêm da capa
 * (como o YT Music); sem capa, da cor dinâmica do sistema. Os ícones são os `BoomIcons` do app.
 * O Android não anima widgets: a barra é redesenhada a cada poucos segundos (ver `BoomWidgetUpdates`).
 */
class BoomPlayerWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = WidgetModelLoader.load(context)
        provideContent {
            // Enquanto o desenho está ativo, ele mesmo relê o estado a cada pedido (a barra anda, os botões mudam).
            val model by produceState(initial) {
                BoomWidgetUpdates.refresh.collect { value = WidgetModelLoader.load(context) }
            }
            GlanceTheme { WidgetContent(model) }
        }
    }
}

private val CornerRadius = 24.dp
private val CardHeight = 84.dp
private val IconSize = 20.dp

@Composable
private fun WidgetContent(model: WidgetModel) {
    val context = LocalContext.current
    val size = LocalSize.current
    val density = context.resources.displayMetrics.density
    val palette = model.palette ?: themePalette(context)
    val open: Action = actionStartActivity(
        context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent(),
    )
    val item = model.item
    // O launcher pode dar uma altura maior que a do desenho: o cartão fica com no máximo CardHeight, centrado.
    val cardHeight = if (size.height < CardHeight) size.height else CardHeight
    Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Box(
        modifier = GlanceModifier.fillMaxWidth().height(cardHeight).background(ColorProvider(Color(palette.background))).cornerRadius(CornerRadius).clickable(open),
    ) {
        Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Cover(model, cardHeight, density, palette)
            Column(modifier = GlanceModifier.fillMaxSize().padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 6.dp)) {
                Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text(
                            text = item?.title ?: context.getString(R.string.feature_widget_nothing),
                            style = TextStyle(color = ColorProvider(Color(palette.primaryText)), fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            maxLines = 1,
                        )
                        Text(
                            text = item?.artist ?: context.getString(R.string.feature_widget_open_hint),
                            style = TextStyle(color = ColorProvider(Color(palette.secondaryText)), fontSize = 12.sp),
                            maxLines = 1,
                        )
                    }
                    if (item != null) Controls(model, palette, density)
                }
                if (item != null) {
                    val barWidth = size.width - cardHeight - 24.dp
                    val bar = drawProgressBar(
                        widthPx = (barWidth.value * density).toInt(),
                        heightPx = (BarDims.HEIGHT * density).toInt(),
                        density = density,
                        fraction = model.fraction,
                        palette = palette,
                    )
                    Image(
                        provider = ImageProvider(bar),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = GlanceModifier.fillMaxWidth().height(BarDims.HEIGHT.dp),
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun Cover(model: WidgetModel, height: androidx.compose.ui.unit.Dp, density: Float, palette: WidgetPalette) {
    val context = LocalContext.current
    val sizePx = (height.value * density).toInt().coerceAtLeast(1)
    val radiusPx = CornerRadius.value * density
    val bitmap = model.cover?.let { roundedLeftCover(it, sizePx, radiusPx) }
        ?: roundedLeftCover(
            // Sem capa: um quadrado da cor de apoio com a nota musical.
            placeholder(sizePx, palette, density),
            sizePx,
            radiusPx,
        )
    Image(
        provider = ImageProvider(bitmap),
        contentDescription = context.getString(R.string.feature_widget_cd_cover),
        contentScale = ContentScale.Crop,
        modifier = GlanceModifier.size(height),
    )
}

private fun placeholder(sizePx: Int, palette: WidgetPalette, density: Float): android.graphics.Bitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888)
    bitmap.eraseColor(withAlpha(palette.primaryText, 0.12f))
    val icon = BoomIcons.MusicNote.toBitmap((IconSize.value * 1.6f * density).toInt(), palette.dimIcon)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawBitmap(icon, (sizePx - icon.width) / 2f, (sizePx - icon.height) / 2f, null)
    return bitmap
}

@Composable
private fun Controls(model: WidgetModel, palette: WidgetPalette, density: Float) {
    val context = LocalContext.current
    val iconPx = (IconSize.value * density).toInt()
    fun icon(vector: ImageVector, color: Int) = ImageProvider(vector.toBitmap(iconPx, color))
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            icon(BoomIcons.Shuffle, if (model.shuffle) palette.accent else palette.dimIcon),
            context.getString(R.string.feature_widget_cd_shuffle),
            actionRunCallback<ShuffleAction>(),
        )
        Box(
            modifier = GlanceModifier.size(width = 44.dp, height = 28.dp).background(ColorProvider(Color(palette.accent))).cornerRadius(14.dp)
                .clickable(actionRunCallback<PlayPauseAction>()),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = icon(if (model.isPlaying) BoomIcons.Pause else BoomIcons.Play, palette.onAccent),
                contentDescription = context.getString(if (model.isPlaying) R.string.feature_widget_cd_pause else R.string.feature_widget_cd_play),
                modifier = GlanceModifier.size(IconSize),
            )
        }
        IconButton(
            icon(if (model.repeat == RepeatMode.One) BoomIcons.RepeatOne else BoomIcons.Repeat, if (model.repeat == RepeatMode.Off) palette.dimIcon else palette.accent),
            context.getString(R.string.feature_widget_cd_repeat),
            actionRunCallback<RepeatAction>(),
        )
        IconButton(
            icon(if (model.favorite) BoomIcons.Favorite else BoomIcons.FavoriteBorder, if (model.favorite) palette.accent else palette.primaryText),
            context.getString(R.string.feature_widget_cd_favorite),
            actionRunCallback<FavoriteAction>(),
        )
    }
}

@Composable
private fun IconButton(provider: ImageProvider, description: String, action: Action) {
    Image(
        provider = provider,
        contentDescription = description,
        modifier = GlanceModifier.size(32.dp).padding(6.dp).clickable(action),
    )
}

/** Sem capa: as cores dinâmicas do sistema (Material You). */
@Composable
private fun themePalette(context: Context): WidgetPalette {
    val colors = GlanceTheme.colors
    val background = colors.surfaceVariant.getColor(context).toArgb()
    val text = colors.onSurface.getColor(context).toArgb()
    return WidgetPalette(
        background = background,
        primaryText = text,
        secondaryText = withAlpha(text, 0.7f),
        accent = colors.primary.getColor(context).toArgb(),
        onAccent = colors.onPrimary.getColor(context).toArgb(),
        track = withAlpha(text, 0.25f),
        dimIcon = withAlpha(text, 0.5f),
    )
}
