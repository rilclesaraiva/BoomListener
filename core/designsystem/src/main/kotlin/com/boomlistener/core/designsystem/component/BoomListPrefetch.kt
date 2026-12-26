// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import android.graphics.Bitmap
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Quantas telas à frente (no sentido da rolagem) e atrás ficam prontas. */
private const val SCREENS_AHEAD = 3
private const val SCREENS_BEHIND = 1

/**
 * Deixa as capas em volta da tela já na [BoomImageMemory]: 3 telas à frente no sentido da rolagem e 1 atrás, do mais
 * perto para o mais longe, uma de cada vez. Rolar rápido encontra as linhas já prontas em vez de passar pela capa de
 * reserva. O que fica para trás sai da memória comum sozinho (a que foi menos usada sai primeiro). Mesma ideia do
 * `ThumbnailPrefetch` do Helix Gallery. Uma nova posição interrompe o trabalho da anterior.
 *
 * @param itemOffset índice, na lista, do primeiro item de [pinAt] (o que vem antes são títulos e cabeçalhos).
 * @param keyAt chave da memória da imagem do item [index] de dados (a mesma da linha), ou `null` se não tem.
 * @param load carrega a imagem do item [index] de dados.
 */
@Composable
fun PrefetchListImages(
    state: LazyListState,
    itemCount: Int,
    itemOffset: Int,
    keyAt: (Int) -> String?,
    load: suspend (Int) -> Bitmap?,
) {
    val currentKeyAt by rememberUpdatedState(keyAt)
    val currentLoad by rememberUpdatedState(load)
    val currentCount by rememberUpdatedState(itemCount)
    LaunchedEffect(state, itemOffset) {
        var lastFirst = -1
        var forward = true
        snapshotFlow {
            val visible = state.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) null else visible.first().index to visible.last().index
        }.collect { range ->
            if (range == null) return@collect
            val (first, last) = range
            if (lastFirst >= 0 && first != lastFirst) forward = first > lastFirst
            lastFirst = first
            val screen = (last - first + 1).coerceAtLeast(1)
            val dataFirst = first - itemOffset
            val dataLast = last - itemOffset
            val from = (if (forward) dataFirst - screen * SCREENS_BEHIND else dataFirst - screen * SCREENS_AHEAD).coerceAtLeast(0)
            val to = (if (forward) dataLast + screen * SCREENS_AHEAD else dataLast + screen * SCREENS_BEHIND).coerceAtMost(currentCount - 1)
            if (to < from) return@collect
            val order = if (forward) {
                (dataFirst.coerceAtLeast(from)..to) + (from until dataFirst.coerceAtLeast(from)).reversed()
            } else {
                (from..dataLast.coerceAtMost(to)).reversed() + (dataLast.coerceAtMost(to) + 1..to)
            }
            for (index in order) {
                currentCoroutineContext().ensureActive()
                val key = currentKeyAt(index) ?: continue
                if (BoomImageMemory.get(key) != null) continue
                currentLoad(index)?.let { BoomImageMemory.put(key, it.asImageBitmap()) }
            }
        }
    }
}
