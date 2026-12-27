// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.boomlistener.core.designsystem.theme.boomFastSpatialSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Um gesto de deslizar a linha: o fundo mostra [icon] e [label] enquanto o dedo puxa; passando do limite (com uma
 * vibração) e soltando, [onTriggered] roda. Com [slidesOut] a linha sai da tela (quem chama a tira da lista; se ela
 * continuar ali depois de um tempo, volta ao lugar); sem, a linha volta ao lugar na hora.
 */
class BoomSwipeAction(
    val icon: ImageVector,
    val label: String,
    val container: Color,
    val onContainer: Color,
    val slidesOut: Boolean = false,
    val onTriggered: () -> Unit,
)

/**
 * Linha que desliza para a direita ([startToEnd]) e/ou para a esquerda ([endToStart]), como nas ações por gesto do
 * Gmail. Sem ação para um lado, esse lado nem anda. [containerColor] é o fundo da linha enquanto ela está sendo puxada
 * (parado, a linha se desenha como sempre).
 */
@Composable
fun BoomSwipeActions(
    containerColor: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    startToEnd: BoomSwipeAction? = null,
    endToStart: BoomSwipeAction? = null,
    content: @Composable () -> Unit,
) {
    // A estrutura é a mesma com o gesto ligado ou desligado (só o `draggable` muda): antes, desligar trocava o conteúdo
    // para outro ramo do código, a linha era recriada e o gesto em andamento nela morria. Foi assim que o arraste das
    // 3 barrinhas da fila parava 30 ms depois de começar (registro `fila` de 27/12/2026: o arraste ligava `dragging`,
    // isto desligava o deslizar de todas as linhas e a linha arrastada era recriada).
    val active = enabled && (startToEnd != null || endToStart != null)
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val spec = boomFastSpatialSpec<Float>()
    var offsetPx by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    var armed by remember { mutableStateOf(false) }
    val right = rememberUpdatedState(startToEnd)
    val left = rememberUpdatedState(endToStart)
    val threshold = widthPx * TRIGGER_FRACTION

    fun limit(value: Float): Float = value.coerceIn(
        if (left.value != null) -widthPx else 0f,
        if (right.value != null) widthPx else 0f,
    )

    val dragState = rememberDraggableState { delta ->
        val next = limit(offsetPx + delta)
        offsetPx = next
        val nowArmed = abs(next) >= threshold
        if (nowArmed && !armed) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        armed = nowArmed
    }

    suspend fun animateTo(target: Float) = animate(offsetPx, target, animationSpec = spec) { v, _ -> offsetPx = v }

    Box(
        modifier
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .clipToBounds()
            .draggable(
                state = dragState,
                enabled = active,
                orientation = Orientation.Horizontal,
                onDragStopped = {
                    val value = offsetPx
                    val action = if (value > 0f) right.value else left.value
                    armed = false
                    if (action != null && abs(value) >= threshold) {
                        if (action.slidesOut) {
                            scope.launch {
                                animateTo(if (value > 0f) widthPx else -widthPx)
                                action.onTriggered()
                                // Ainda na lista (a ação foi recusada): volta ao lugar.
                                delay(SLIDE_OUT_RETURN_MS)
                                animateTo(0f)
                            }
                        } else {
                            action.onTriggered()
                            scope.launch { animateTo(0f) }
                        }
                    } else {
                        scope.launch { animateTo(0f) }
                    }
                },
            ),
    ) {
        val value = offsetPx
        val action = if (value > 0f) startToEnd else if (value < 0f) endToStart else null
        if (action != null) {
            val progress = (abs(value) / threshold).coerceIn(0f, 1f)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (value > 0f) androidx.compose.foundation.layout.Arrangement.Start else androidx.compose.foundation.layout.Arrangement.End,
                modifier = Modifier
                    .matchParentSize()
                    .background(action.container)
                    .padding(horizontal = 24.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.graphicsLayer { alpha = progress; scaleX = 0.8f + 0.2f * progress; scaleY = 0.8f + 0.2f * progress },
                ) {
                    Icon(action.icon, contentDescription = null, tint = action.onContainer)
                    Text(
                        action.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = action.onContainer,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
        Box(
            Modifier
                .offset { IntOffset(value.roundToInt(), 0) }
                .then(if (value != 0f) Modifier.background(containerColor) else Modifier),
        ) { content() }
    }
}


/** Quanto da largura precisa ser puxado para valer. */
private const val TRIGGER_FRACTION = 0.3f

/** Depois de sair da tela, quanto esperar a lista tirar a linha antes de trazê-la de volta. */
private const val SLIDE_OUT_RETURN_MS = 1_500L
