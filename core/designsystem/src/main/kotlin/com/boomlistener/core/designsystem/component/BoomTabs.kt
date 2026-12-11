// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Abas de texto no estilo M3. O indicador anda junto com [position] (aba atual + fração do arrasto),
 * então acompanha o dedo quando a página abaixo é puxada e termina o caminho em mola.
 *
 * [position] é lido só na hora de desenhar (não recompõe a cada quadro).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoomTabs(
    titles: List<String>,
    selected: Int,
    position: () -> Float,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableIntStateOf(0) }
    val indicatorWidth = 24.dp
    val indicatorHeight = 3.dp
    val color = MaterialTheme.colorScheme.primary
    Box(modifier.onSizeChanged { widthPx = it.width }) {
        // O indicador próprio (abaixo) substitui o do M3, que só pula de uma aba para a outra.
        PrimaryTabRow(selectedTabIndex = selected, indicator = {}) {
            titles.forEachIndexed { index, title ->
                Tab(
                    selected = index == selected,
                    onClick = { onSelect(index) },
                    text = { Text(title) },
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .graphicsLayer {
                    val tabWidth = if (titles.isEmpty()) 0f else widthPx.toFloat() / titles.size
                    translationX = (position() + 0.5f) * tabWidth - indicatorWidth.toPx() / 2f
                }
                .size(indicatorWidth, indicatorHeight)
                .background(color, RoundedCornerShape(topStart = indicatorHeight, topEnd = indicatorHeight)),
        )
    }
}
