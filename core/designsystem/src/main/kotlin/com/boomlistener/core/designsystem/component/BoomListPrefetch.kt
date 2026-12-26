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

/** Uma imagem para deixar pronta: a chave da [BoomImageMemory] (a mesma da linha) e como carregá-la. */
class PrefetchImage(val key: String, val load: suspend () -> Bitmap?)

/**
 * Deixa as imagens em volta da tela já na [BoomImageMemory]: 3 telas à frente no sentido da rolagem e 1 atrás, do mais
 * perto para o mais longe, uma de cada vez. Rolar rápido encontra as linhas já prontas em vez de passar pela capa de
 * reserva. O que fica para trás sai da memória comum sozinho (a que foi menos usada sai primeiro). Mesma ideia do
 * `ThumbnailPrefetch` do Helix Gallery. Uma nova posição interrompe o trabalho da anterior.
 *
 * @param imagesAt as imagens do item da lista no índice [lazyIndex] (vazio para título, cabeçalho e o que não tem imagem).
 */
@Composable
fun PrefetchListImages(state: LazyListState, imagesAt: (lazyIndex: Int) -> List<PrefetchImage>) {
    val currentImagesAt by rememberUpdatedState(imagesAt)
    LaunchedEffect(state) {
        var lastFirst = -1
        var forward = true
        snapshotFlow {
            val info = state.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) null else Triple(visible.first().index, visible.last().index, info.totalItemsCount)
        }.collect { range ->
            if (range == null) return@collect
            val (first, last, total) = range
            if (lastFirst >= 0 && first != lastFirst) forward = first > lastFirst
            lastFirst = first
            val screen = (last - first + 1).coerceAtLeast(1)
            val from = (if (forward) first - screen * SCREENS_BEHIND else first - screen * SCREENS_AHEAD).coerceAtLeast(0)
            val to = (if (forward) last + screen * SCREENS_AHEAD else last + screen * SCREENS_BEHIND).coerceAtMost(total - 1)
            if (to < from) return@collect
            val order = if (forward) (first..to) + (from until first).reversed() else (from..last).reversed() + (last + 1..to)
            for (index in order) {
                for (image in currentImagesAt(index)) {
                    currentCoroutineContext().ensureActive()
                    if (BoomImageMemory.get(image.key) != null) continue
                    image.load()?.let { BoomImageMemory.put(image.key, it.asImageBitmap()) }
                }
            }
        }
    }
}
