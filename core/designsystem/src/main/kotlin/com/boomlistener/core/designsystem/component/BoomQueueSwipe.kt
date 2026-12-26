// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.boomlistener.core.designsystem.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * O aviso com "Desfazer" que aparece depois de um gesto na fila ("Removida da fila", "Toca a seguir"). Um aviso novo
 * troca o anterior. Quem desenha o [BoomUndoSnackbarHost] decide onde ele fica; [scope] é o que o mantém vivo mesmo
 * quando a linha que o pediu sai da tela.
 */
class BoomUndoHost(private val scope: CoroutineScope) {
    val state = SnackbarHostState()

    fun show(message: String, undoLabel: String, onUndo: () -> Unit) {
        scope.launch {
            state.currentSnackbarData?.dismiss()
            if (state.showSnackbar(message, undoLabel, withDismissAction = false, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                onUndo()
            }
        }
    }
}

/** O aviso de desfazer da tela onde a linha está (o `:app` fornece o das telas; a fila do player, o dela). */
val LocalBoomUndoHost = staticCompositionLocalOf<BoomUndoHost?> { null }

@Composable
fun BoomUndoSnackbarHost(host: BoomUndoHost, modifier: Modifier = Modifier) {
    SnackbarHost(host.state, modifier)
}

/**
 * Verdadeiro numa sala em que esta pessoa não pode mudar a ordem da fila (3 ou mais pessoas, sem o controle geral): o
 * "tocar a seguir" por gesto vira "adicionar à fila", que entra no fim.
 */
val LocalQueueAppendOnly = staticCompositionLocalOf { false }

/** Os gestos de fila que as listas oferecem. */
enum class BoomQueueSwipe { PlayNext, AddToQueue, RemoveFromQueue }

/**
 * O gesto [kind] pronto: ícone, texto e cores do Material 3. Ao soltar, roda [onTriggered] e mostra o aviso com
 * "Desfazer", que roda [onUndo].
 */
@Composable
fun rememberQueueSwipeAction(kind: BoomQueueSwipe, onTriggered: () -> Unit, onUndo: () -> Unit): BoomSwipeAction {
    val host = LocalBoomUndoHost.current
    val colors = MaterialTheme.colorScheme
    val label = stringResource(
        when (kind) {
            BoomQueueSwipe.PlayNext -> R.string.core_designsystem_swipe_play_next
            BoomQueueSwipe.AddToQueue -> R.string.core_designsystem_swipe_add_to_queue
            BoomQueueSwipe.RemoveFromQueue -> R.string.core_designsystem_swipe_remove
        },
    )
    val message = stringResource(
        when (kind) {
            BoomQueueSwipe.PlayNext -> R.string.core_designsystem_swipe_played_next
            BoomQueueSwipe.AddToQueue -> R.string.core_designsystem_swipe_added_to_queue
            BoomQueueSwipe.RemoveFromQueue -> R.string.core_designsystem_swipe_removed
        },
    )
    val undo = stringResource(R.string.core_designsystem_swipe_undo)
    val remove = kind == BoomQueueSwipe.RemoveFromQueue
    return BoomSwipeAction(
        icon = if (remove) BoomIcons.RemoveCircle else BoomIcons.QueuePlayNext,
        label = label,
        container = if (remove) colors.errorContainer else colors.primaryContainer,
        onContainer = if (remove) colors.onErrorContainer else colors.onPrimaryContainer,
        slidesOut = remove,
        onTriggered = {
            onTriggered()
            host?.show(message, undo, onUndo)
        },
    )
}
