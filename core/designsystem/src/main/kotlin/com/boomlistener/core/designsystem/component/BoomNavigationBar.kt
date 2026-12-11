// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.boomlistener.core.designsystem.theme.boomSpatialSpec
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Um destino da [BoomNavigationBar]. */
class BoomNavItem(val icon: ImageVector, val label: String)

/**
 * Barra de navegação do M3 em que o marcador (a pílula atrás do ícone) desliza em mola
 * de uma aba para a outra, em vez de sumir numa e aparecer na outra.
 *
 * O marcador acompanha a posição medida do ícone da aba escolhida, então não depende das
 * medidas internas do M3.
 */
@Composable
fun BoomNavigationBar(
    items: List<BoomNavItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    // Centro de cada ícone, já relativo ao contêiner dos itens (medido com o mesmo referencial).
    val centers = remember { mutableStateMapOf<Int, Offset>() }
    var box by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val x = remember { Animatable(Float.NaN) }
    val y = remember { Animatable(Float.NaN) }
    val spec = boomSpatialSpec<Float>()
    val pillWidth = with(density) { 64.dp.toPx() }
    val pillHeight = with(density) { 32.dp.toPx() }

    val target = centers[selected]
    LaunchedEffect(target) {
        val center = target ?: return@LaunchedEffect
        if (x.value.isNaN()) {
            // Primeira medida: já nasce no lugar, sem deslizar de um canto.
            x.snapTo(center.x)
            y.snapTo(center.y)
        } else {
            coroutineScope {
                launch { x.animateTo(center.x, spec) }
                launch { y.animateTo(center.y, spec) }
            }
        }
    }

    NavigationBar(modifier) {
        Box(Modifier.weight(1f).onGloballyPositioned { box = it }) {
            if (!x.value.isNaN()) {
                Box(
                    Modifier
                        .offset { IntOffset((x.value - pillWidth / 2f).roundToInt(), (y.value - pillHeight / 2f).roundToInt()) }
                        .size(64.dp, 32.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.large),
                )
            }
            Row(Modifier.fillMaxWidth()) {
                items.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = index == selected,
                        onClick = { onSelect(index) },
                        icon = {
                            Icon(
                                item.icon,
                                contentDescription = null,
                                modifier = Modifier.onGloballyPositioned { icon ->
                                    val parent = box?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                                    if (!icon.isAttached) return@onGloballyPositioned
                                    val center = parent.localPositionOf(icon, Offset(icon.size.width / 2f, icon.size.height / 2f))
                                    if (centers[index] != center) centers[index] = center
                                },
                            )
                        },
                        label = { Text(item.label) },
                        // O marcador é o de cima; o do M3 fica invisível.
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent),
                    )
                }
            }
        }
    }
}
