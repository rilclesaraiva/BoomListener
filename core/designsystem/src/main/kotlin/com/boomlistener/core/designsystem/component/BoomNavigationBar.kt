// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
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
                    val isSelected = index == selected
                    // Item feito à mão (sem o NavigationBarItem do M3, que desenha o próprio indicador):
                    // a única marcação é a pílula que desliza.
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            // Sem o ripple retangular padrão (ficava uma caixa grande atrás do item): o feedback é a pílula.
                            .selectable(
                                selected = isSelected,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(index) },
                            )
                            .padding(top = 12.dp, bottom = 16.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(64.dp, 32.dp)
                                .onGloballyPositioned { slot ->
                                    val parent = box?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                                    if (!slot.isAttached) return@onGloballyPositioned
                                    val center = parent.localPositionOf(slot, Offset(slot.size.width / 2f, slot.size.height / 2f))
                                    if (centers[index] != center) centers[index] = center
                                },
                        ) {
                            Icon(
                                item.icon,
                                contentDescription = null,
                                tint = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            item.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
