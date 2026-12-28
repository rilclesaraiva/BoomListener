// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.boomlistener.core.designsystem.theme.boomEffectsSpec
import kotlinx.coroutines.delay

/** O que o botão de tocar mostra. */
private enum class PlayPauseFace { Play, Pause, Loading }

/**
 * O ícone do botão de tocar/pausar, com três estados que se trocam com esmaecimento: tocar, pausar e **carregando**
 * (o indicador Expressive, formas que se transformam). Carregando vale quando a pessoa quer ouvir e o som ainda não
 * está saindo (ouvir junto esperando os dois aparelhos, música carregando, depois de pular na barra). Só aparece se
 * durar mais que [LoadingDelayMs], para uma espera curta não piscar.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoomPlayPauseIcon(
    isPlaying: Boolean,
    isBuffering: Boolean,
    playDescription: String,
    pauseDescription: String,
    loadingDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    var loadingShown by remember { mutableStateOf(false) }
    LaunchedEffect(isBuffering) {
        if (isBuffering) {
            delay(LoadingDelayMs)
            loadingShown = true
        } else {
            loadingShown = false
        }
    }
    val face = if (loadingShown && isBuffering) PlayPauseFace.Loading else if (isPlaying) PlayPauseFace.Pause else PlayPauseFace.Play
    val fade = boomEffectsSpec<Float>()
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = face,
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            label = "playPauseFace",
        ) { shown ->
            when (shown) {
                PlayPauseFace.Play -> Icon(BoomIcons.Play, playDescription, Modifier.size(size))
                PlayPauseFace.Pause -> Icon(BoomIcons.Pause, pauseDescription, Modifier.size(size))
                PlayPauseFace.Loading -> LoadingIndicator(
                    modifier = Modifier.size(size).semantics { contentDescription = loadingDescription },
                    color = LocalContentColor.current,
                )
            }
        }
    }
}

/** Quanto a espera precisa durar para o botão mostrar "carregando". */
private const val LoadingDelayMs = 250L
