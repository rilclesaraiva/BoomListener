// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** Abas de texto no estilo M3 (indicador embaixo da aba ativa). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoomTabs(
    titles: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    PrimaryTabRow(selectedTabIndex = selected, modifier = modifier) {
        titles.forEachIndexed { index, title ->
            Tab(
                selected = index == selected,
                onClick = { onSelect(index) },
                text = { Text(title) },
            )
        }
    }
}

/**
 * Deslizar na horizontal troca de aba (esquerda: a próxima; direita: a anterior).
 * Só reage a arrastos horizontais, então a rolagem vertical da lista continua igual.
 */
@Composable
fun Modifier.swipeBetweenTabs(selected: Int, count: Int, onSelect: (Int) -> Unit): Modifier {
    val thresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    val current by rememberUpdatedState(selected)
    val change by rememberUpdatedState(onSelect)
    return pointerInput(count) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragCancel = { total = 0f },
            onDragEnd = {
                when {
                    total <= -thresholdPx && current < count - 1 -> change(current + 1)
                    total >= thresholdPx && current > 0 -> change(current - 1)
                }
                total = 0f
            },
        ) { _, delta -> total += delta }
    }
}
