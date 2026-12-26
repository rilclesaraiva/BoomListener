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
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.fillMaxHeight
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

/**
 * Widget de tela inicial, como o do YT Music: capa quadrada, "título – artista" numa linha só e três botões
 * simples (anterior, tocar/pausar, próxima), sem barra de progresso. O fundo vem da capa; sem capa, da cor
 * dinâmica do sistema. Os ícones são os `BoomIcons` do app.
 */
class BoomPlayerWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = WidgetModelLoader.load(context)
        provideContent {
            // Enquanto o desenho está ativo, ele mesmo relê o estado a cada pedido (música e tocar/pausar).
            val model by produceState(initial) {
                BoomWidgetUpdates.refresh.collect { value = WidgetModelLoader.load(context) }
            }
            GlanceTheme { WidgetContent(model) }
        }
    }
}

private val CornerRadius = 24.dp
private val CardHeight = 76.dp
private val IconSize = 44.dp

/** Coração e aleatório são desenhados menores (as formas deles enchem mais a caixa que as setas e o play). */
private const val SmallFill = 0.72f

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
                Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 2.dp)) {
                    // Como o YT Music: o nome por cima e, embaixo, a fileira de botões.
                    Text(
                        text = if (item != null) widgetLine(item.title, item.artist) else context.getString(R.string.feature_widget_nothing),
                        style = TextStyle(color = ColorProvider(Color(palette.primaryText)), fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        modifier = GlanceModifier.fillMaxWidth(),
                    )
                    if (item != null) Controls(model, palette, density)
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
    val icon = BoomIcons.MusicNote.toBitmap((IconSize.value * 0.9f * density).toInt(), palette.dimIcon)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawBitmap(icon, (sizePx - icon.width) / 2f, (sizePx - icon.height) / 2f, null)
    return bitmap
}

@Composable
private fun ColumnScope.Controls(model: WidgetModel, palette: WidgetPalette, density: Float) {
    val context = LocalContext.current
    val iconPx = (IconSize.value * density).toInt()
    fun icon(vector: ImageVector, fill: Float = 1f) = ImageProvider(vector.toBitmap(iconPx, palette.primaryText, fill))
    // Cinco espaços iguais, nos mesmos lugares do YT Music: coração onde ele tem "não gosto", aleatório onde
    // tem "gosto" (aceso quando ligado, apagado quando desligado) e os três do meio iguais aos dele.
    Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
        Slot {
            // Música de outra pessoa da sala não vai para os favoritos: o espaço fica vazio.
            if (model.item?.uri?.startsWith("party:") != true) {
                IconButton(
                    icon(if (model.favorite) BoomIcons.Favorite else BoomIcons.FavoriteBorder, SmallFill),
                    context.getString(R.string.feature_widget_cd_favorite),
                    actionRunCallback<FavoriteAction>(),
                )
            }
        }
        Slot { IconButton(icon(BoomIcons.SkipPrevious), context.getString(R.string.feature_widget_cd_previous), actionRunCallback<PreviousAction>()) }
        Slot {
            IconButton(
                icon(if (model.isPlaying) BoomIcons.Pause else BoomIcons.Play),
                context.getString(if (model.isPlaying) R.string.feature_widget_cd_pause else R.string.feature_widget_cd_play),
                actionRunCallback<PlayPauseAction>(),
            )
        }
        Slot { IconButton(icon(BoomIcons.SkipNext), context.getString(R.string.feature_widget_cd_next), actionRunCallback<NextAction>()) }
        Slot {
            IconButton(
                ImageProvider(BoomIcons.Shuffle.toBitmap(iconPx, if (model.shuffle) palette.primaryText else palette.dimIcon, SmallFill)),
                context.getString(R.string.feature_widget_cd_shuffle),
                actionRunCallback<ShuffleAction>(),
            )
        }
    }
}

@Composable
private fun RowScope.Slot(content: @Composable () -> Unit) {
    Box(modifier = GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun IconButton(provider: ImageProvider, description: String, action: Action) {
    Image(
        provider = provider,
        contentDescription = description,
        modifier = GlanceModifier.size(52.dp).padding(4.dp).clickable(action),
    )
}

/** Sem capa: as cores dinâmicas do sistema (Material You). */
@Composable
private fun themePalette(context: Context): WidgetPalette {
    val colors = GlanceTheme.colors
    val text = colors.onSurface.getColor(context).toArgb()
    return WidgetPalette(
        background = colors.surfaceVariant.getColor(context).toArgb(),
        primaryText = text,
        dimIcon = withAlpha(text, 0.5f),
    )
}
