// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

import android.Manifest
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import com.boomlistener.core.designsystem.component.BoomOnScrim
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.boomlistener.core.designsystem.component.BoomArtwork
import com.boomlistener.core.designsystem.component.BoomIcons
import com.boomlistener.core.designsystem.component.BoomLoading
import com.boomlistener.core.designsystem.component.BoomModalSheet
import com.boomlistener.core.designsystem.component.BoomPageTitle
import com.boomlistener.core.designsystem.component.BoomScreenScaffold
import com.boomlistener.core.designsystem.theme.boomFastSpatialSpec
import com.boomlistener.core.designsystem.theme.boomSpatialSpec
import com.boomlistener.data.deezer.TrackCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Quantas cartas aparecem empilhadas (a da frente e as bordas das de trás). */
private const val VISIBLE_CARDS = 3

/** Quanto do lado da tela o dedo precisa passar para a carta ser decidida. */
private const val DECIDE_FRACTION = 0.3f

/** Liga os botões embaixo à carta da frente (que sabe animar a saída). */
private class CardController {
    var fling: (right: Boolean) -> Unit = {}
}

@Composable
private fun CardField.label(): String = stringResource(
    when (this) {
        CardField.Title -> R.string.feature_tageditor_field_title
        CardField.Artist -> R.string.feature_tageditor_field_artist
        CardField.Album -> R.string.feature_tageditor_field_album
        CardField.AlbumArtist -> R.string.feature_tageditor_field_album_artist
        CardField.Year -> R.string.feature_tageditor_field_year
        CardField.Genre -> R.string.feature_tageditor_field_genre
        CardField.Track -> R.string.feature_tageditor_field_track
        CardField.Disc -> R.string.feature_tageditor_field_disc
    },
)

/**
 * Corrigir automaticamente: uma carta por música, empilhadas. Direita aceita o que foi achado, esquerda
 * deixa para corrigir à mão depois. Aceitar não grava: o botão "Gravar" (sempre à vista) grava as aceitas
 * de uma vez, e sair com aceitas pendentes pergunta antes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutoCardsScreen(
    viewModel: AutoCardsViewModel,
    onBack: () -> Unit,
    onEditTracks: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showExit by remember { mutableStateOf(false) }
    var leaveAfterWrite by remember { mutableStateOf(false) }
    val controller = remember { CardController() }

    val deniedMessage = stringResource(R.string.feature_tageditor_permission_denied)
    val failedTemplate = R.string.feature_tageditor_cards_save_failed

    // Android 11+: uma caixa do sistema para o grupo todo; antes disso, uma por arquivo.
    val writeRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        viewModel.onAccessResult(result.resultCode == Activity.RESULT_OK)
    }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.onAccessResult(granted)
    }
    val context = LocalContext.current
    val currentOnBack by rememberUpdatedState(onBack)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is AutoCardsEvent.AskAccess -> writeRequest.launch(IntentSenderRequest.Builder(event.request).build())
                AutoCardsEvent.AskStorage -> storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                AutoCardsEvent.Denied -> {
                    leaveAfterWrite = false
                    snackbar.showSnackbar(deniedMessage)
                }
                is AutoCardsEvent.Written -> {
                    if (leaveAfterWrite && event.failed == 0) {
                        currentOnBack()
                    } else {
                        leaveAfterWrite = false
                        val text = if (event.failed > 0) {
                            context.getString(failedTemplate, event.failed)
                        } else {
                            context.resources.getQuantityString(R.plurals.feature_tageditor_cards_saved, event.saved, event.saved)
                        }
                        snackbar.showSnackbar(text)
                    }
                }
            }
        }
    }

    val leave: () -> Unit = {
        if (!state.writing) {
            if (state.accepted > 0) {
                showExit = true
            } else {
                onBack()
            }
        }
    }
    BackHandler(enabled = state.accepted > 0 || state.writing, onBack = leave)

    BoomScreenScaffold(
        title = stringResource(R.string.feature_tageditor_cards_title),
        onBack = leave,
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {},
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            BoomPageTitle(stringResource(R.string.feature_tageditor_cards_title), hasBack = true, large = true)
            if (state.finished) {
                Summary(
                    state = state,
                    onSave = viewModel::commit,
                    onOpenSkipped = { onEditTracks(viewModel.skippedList()) },
                    onFinish = leave,
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(
                                R.string.feature_tageditor_cards_progress,
                                (state.decided + 1).coerceAtMost(state.total.coerceAtLeast(1)),
                                state.total,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.feature_tageditor_cards_fill_only),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Switch(checked = state.fillOnly, onCheckedChange = viewModel::setFillOnly)
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                    if (state.deck.isEmpty()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            BoomLoading()
                            Text(
                                stringResource(R.string.feature_tageditor_cards_preparing),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        CardStack(
                            deck = state.deck,
                            fillOnly = state.fillOnly,
                            controller = controller,
                            onAccept = viewModel::accept,
                            onSkip = viewModel::skip,
                            onChoose = viewModel::choose,
                            loadCover = viewModel::remoteCover,
                        )
                    }
                }
                Text(
                    stringResource(R.string.feature_tageditor_cards_swipe_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                )
                val front = state.deck.firstOrNull()
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = { controller.fling(false) },
                        enabled = front != null && !state.writing,
                        modifier = Modifier.size(64.dp),
                    ) { Icon(BoomIcons.Close, stringResource(R.string.feature_tageditor_cards_skip)) }
                    IconButton(onClick = viewModel::undo, enabled = state.canUndo && !state.writing) {
                        Icon(BoomIcons.Restore, stringResource(R.string.feature_tageditor_cards_undo))
                    }
                    FilledIconButton(
                        onClick = { controller.fling(true) },
                        enabled = front?.body is CardBody.Ready && !state.writing,
                        modifier = Modifier.size(64.dp),
                    ) { Icon(BoomIcons.Check, stringResource(R.string.feature_tageditor_cards_accept)) }
                }
                SaveButton(state, viewModel::commit, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp))
            }
        }
    }

    if (showExit) {
        BoomModalSheet(onDismissRequest = { showExit = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.feature_tageditor_cards_exit_title), style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(R.string.feature_tageditor_cards_exit_message),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        showExit = false
                        leaveAfterWrite = true
                        viewModel.commit()
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) { Text(stringResource(R.string.feature_tageditor_cards_exit_save)) }
                TextButton(
                    onClick = {
                        showExit = false
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.feature_tageditor_cards_exit_discard)) }
                TextButton(onClick = { showExit = false }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.feature_tageditor_cards_exit_keep))
                }
            }
        }
    }
}

/** "Gravar N músicas", sempre à vista enquanto há aceitas (ou gravando). */
@Composable
private fun SaveButton(state: AutoCardsState, onSave: () -> Unit, modifier: Modifier = Modifier) {
    if (state.accepted == 0 && !state.writing) return
    Button(onClick = onSave, enabled = !state.writing && state.accepted > 0, modifier = modifier) {
        Text(
            if (state.writing) {
                stringResource(R.string.feature_tageditor_cards_saving)
            } else {
                pluralStringResource(R.plurals.feature_tageditor_cards_save, state.accepted, state.accepted)
            },
        )
    }
}

@Composable
private fun Summary(state: AutoCardsState, onSave: () -> Unit, onOpenSkipped: () -> Unit, onFinish: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.feature_tageditor_cards_done_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(
                R.string.feature_tageditor_cards_summary,
                state.accepted + state.saved, state.skipped, state.noResult, state.alreadyRight,
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.offline) {
            Text(stringResource(R.string.feature_tageditor_cards_offline), style = MaterialTheme.typography.bodyMedium)
        }
        SaveButton(state, onSave, Modifier.fillMaxWidth())
        if (state.skipped > 0) {
            FilledTonalButton(onClick = onOpenSkipped, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.feature_tageditor_cards_open_skipped, state.skipped))
            }
        }
        TextButton(onClick = onFinish, modifier = Modifier.fillMaxWidth(), enabled = !state.writing) {
            Text(stringResource(R.string.feature_tageditor_cards_finish))
        }
    }
}

/** As cartas empilhadas: a da frente se arrasta; atrás, só as bordas das próximas aparecem. */
@Composable
private fun CardStack(
    deck: List<AutoCard>,
    fillOnly: Boolean,
    controller: CardController,
    onAccept: () -> Unit,
    onSkip: () -> Unit,
    onChoose: (TrackCandidate) -> Unit,
    loadCover: suspend (String, Int) -> android.graphics.Bitmap?,
) {
    val visible = deck.take(VISIBLE_CARDS)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
        // As de trás primeiro, para a da frente ficar por cima.
        visible.asReversed().forEach { card ->
            key(card.uri) {
                CardLayer(
                    card = card,
                    depth = visible.indexOf(card),
                    fillOnly = fillOnly,
                    widthPx = widthPx,
                    controller = controller,
                    onAccept = onAccept,
                    onSkip = onSkip,
                    onChoose = onChoose,
                    loadCover = loadCover,
                )
            }
        }
    }
}

@Composable
private fun CardLayer(
    card: AutoCard,
    depth: Int,
    fillOnly: Boolean,
    widthPx: Float,
    controller: CardController,
    onAccept: () -> Unit,
    onSkip: () -> Unit,
    onChoose: (TrackCandidate) -> Unit,
    loadCover: suspend (String, Int) -> android.graphics.Bitmap?,
) {
    val isTop = depth == 0
    val depthAnim by animateFloatAsState(depth.toFloat(), boomSpatialSpec(), label = "cardDepth")
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val settle = boomSpatialSpec<Float>()
    val flingOut = boomFastSpatialSpec<Float>()
    val canAccept = card.body is CardBody.Ready
    val threshold = widthPx * DECIDE_FRACTION

    fun fling(right: Boolean) {
        scope.launch {
            if (right && !canAccept) {
                offsetX.animateTo(0f, settle)
                return@launch
            }
            offsetX.animateTo(if (right) widthPx * 1.3f else -widthPx * 1.3f, flingOut)
            if (right) onAccept() else onSkip()
        }
    }
    SideEffect { if (isTop) controller.fling = ::fling }

    val swipe = if (isTop) {
        Modifier.pointerInput(card.uri, canAccept) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    val x = offsetX.value
                    when {
                        x > threshold && canAccept -> fling(true)
                        x < -threshold -> fling(false)
                        else -> scope.launch { offsetX.animateTo(0f, settle) }
                    }
                },
                onDragCancel = { scope.launch { offsetX.animateTo(0f, settle) } },
                onHorizontalDrag = { change, delta ->
                    change.consume()
                    scope.launch { offsetX.snapTo(offsetX.value + delta) }
                },
            )
        }
    } else {
        Modifier
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1f - 0.05f * depthAnim
                scaleY = scaleX
                translationY = depthAnim * 18.dp.toPx()
                alpha = 1f - 0.15f * depthAnim
                translationX = offsetX.value
                rotationZ = offsetX.value / widthPx * 10f
            }
            .then(swipe),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            // A próxima carta mostra o conteúdo (prévia ao arrastar); a terceira, só a borda.
            if (depth <= 1) CardContent(card, fillOnly, onChoose, loadCover)
        }
        if (isTop) {
            DecisionBadge(visible = offsetX.value > 0f, strength = (offsetX.value / threshold).coerceIn(0f, 1f), accept = true, Modifier.align(Alignment.TopStart))
            DecisionBadge(visible = offsetX.value < 0f, strength = (-offsetX.value / threshold).coerceIn(0f, 1f), accept = false, Modifier.align(Alignment.TopEnd))
        }
    }
}

/** O "✓" ou "✗" que cresce enquanto a carta é arrastada para o lado. */
@Composable
private fun DecisionBadge(visible: Boolean, strength: Float, accept: Boolean, modifier: Modifier) {
    if (!visible) return
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = if (accept) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (accept) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.padding(20.dp).graphicsLayer {
            alpha = strength
            scaleX = 0.7f + 0.3f * strength
            scaleY = scaleX
        },
    ) {
        Icon(
            if (accept) BoomIcons.Check else BoomIcons.Close,
            contentDescription = null,
            modifier = Modifier.padding(12.dp).size(32.dp),
        )
    }
}

@Composable
private fun CardContent(
    card: AutoCard,
    fillOnly: Boolean,
    onChoose: (TrackCandidate) -> Unit,
    loadCover: suspend (String, Int) -> android.graphics.Bitmap?,
) {
    when (val body = card.body) {
        is CardBody.Ready -> ReadyContent(card, body, fillOnly)
        is CardBody.Choose -> ChooseContent(card, body, onChoose, loadCover)
    }
}

/**
 * A capa inteira (quadrada, sem corte) no topo da carta. Só a parte de baixo, onde ficam o título e o
 * artista, é levemente escurecida (como atrás do visualizador de áudio); o resto da capa fica como é.
 */
@Composable
private fun CoverHero(
    image: ImageBitmap?,
    fallbackText: String,
    modifier: Modifier = Modifier,
    overlay: @Composable ColumnScope.() -> Unit,
) {
    val scrim = MaterialTheme.colorScheme.scrim
    Box(modifier.aspectRatio(1f)) {
        if (image != null) {
            Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                BoomArtwork(image = null, fallbackText = fallbackText, size = CardCoverSize, fallbackIcon = true)
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.45f)
                .background(Brush.verticalGradient(listOf(Color.Transparent, scrim.copy(alpha = 0.7f)))),
        )
        CompositionLocalProvider(LocalContentColor provides BoomOnScrim) {
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp)) { overlay() }
        }
    }
}

@Composable
private fun ReadyContent(card: AutoCard, body: CardBody.Ready, fillOnly: Boolean) {
    val outcome = remember(card, body, fillOnly) { card.outcome(fillOnly) }
    // A capa grande é a que ficará no arquivo: a encontrada, se vai trocar; senão a atual.
    val bigPx = with(LocalDensity.current) { BigCoverSize.roundToPx() }
    val newCover = outcome?.cover
    val current by produceState<ImageBitmap?>(null, card.currentCover) {
        value = card.currentCover?.let { bytes -> withContext(Dispatchers.Default) { decodeSampled(bytes, bigPx) } }
    }
    val found by produceState<ImageBitmap?>(null, newCover) {
        value = newCover?.let { bytes -> withContext(Dispatchers.Default) { decodeSampled(bytes, bigPx) } }
    }
    val shownTitle = outcome?.tags?.title?.ifBlank { card.current.title } ?: card.current.title
    val shownArtist = outcome?.tags?.artist.orEmpty().ifBlank { card.current.artist }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        CoverHero(found ?: current, shownTitle, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(shownTitle, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (shownArtist.isNotBlank()) {
                        Text(shownArtist, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (newCover != null) {
                    // A capa de hoje, pequena, para comparar com a grande (a nova).
                    CoverWithLabel(current, shownTitle, stringResource(R.string.feature_tageditor_cards_cover_yours), size = 56.dp, labelColor = BoomOnScrim)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.feature_tageditor_auto_match, (body.proposal.candidate.confidence * 100).toInt()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                // Dois botões: as tags que a música tem hoje ou as que ficarão com o que foi achado.
                var showCurrent by rememberSaveable(card.uri) { mutableStateOf(false) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showCurrent,
                        onClick = { showCurrent = false },
                        label = { Text(stringResource(R.string.feature_tageditor_cards_tab_found)) },
                    )
                    FilterChip(
                        selected = showCurrent,
                        onClick = { showCurrent = true },
                        label = { Text(stringResource(R.string.feature_tageditor_cards_tab_current)) },
                    )
                }
                if (showCurrent) {
                    fieldValues(card.current).forEach { (field, value) ->
                        FieldLine(field.label(), value.ifBlank { "—" }, changed = false)
                    }
                } else {
                    val changed = outcome?.changes.orEmpty().associateBy { it.field }
                    fieldValues(outcome?.tags ?: card.current).forEach { (field, value) ->
                        val change = changed[field]
                        if (change != null && change.before.isNotBlank()) {
                            Column {
                                Text(field.label(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        change.before,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textDecoration = TextDecoration.LineThrough,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Icon(BoomIcons.ChevronRight, contentDescription = null, modifier = Modifier.padding(horizontal = 4.dp).size(18.dp))
                                    Text(
                                        change.after,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
                            }
                        } else {
                            FieldLine(field.label(), value.ifBlank { "—" }, changed = change != null)
                        }
                    }
                }
                if (!showCurrent && outcome?.cover != null) {
                    // Por que a capa vai trocar: sem capa no arquivo, ou a encontrada é maior.
                    val offered = imageSize(outcome.cover)
                    val have = card.currentCover?.let { imageSize(it) }
                    val offeredPx = offered?.let { stringResource(R.string.feature_tageditor_cards_cover_size, it.first, it.second) }
                    val havePx = have?.let { stringResource(R.string.feature_tageditor_cards_cover_size, it.first, it.second) }
                    Text(
                        text = when {
                            card.currentCover == null && offeredPx != null -> stringResource(R.string.feature_tageditor_cards_cover_reason_missing, offeredPx)
                            card.currentCover == null -> stringResource(R.string.feature_tageditor_cards_cover_reason_missing_unknown)
                            offeredPx != null && havePx != null -> stringResource(R.string.feature_tageditor_cards_cover_reason_better, offeredPx, havePx)
                            else -> stringResource(R.string.feature_tageditor_cards_cover_reason_different)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            stringResource(
                                if (outcome?.lyricsFound == true) R.string.feature_tageditor_cards_lyrics_found else R.string.feature_tageditor_cards_lyrics_none,
                            ),
                        )
                    },
                    leadingIcon = if (outcome?.lyricsFound == true) {
                        { Icon(BoomIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else {
                        null
                    },
                )
                if (outcome?.hasChanges != true) {
                    Text(stringResource(R.string.feature_tageditor_cards_nothing), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Um campo da carta: o nome e o valor (em destaque quando foi o que mudou). */
@Composable
private fun FieldLine(label: String, value: String, changed: Boolean) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (changed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun CoverWithLabel(image: ImageBitmap?, title: String, label: String, size: Dp = CardCoverSize, labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoomArtwork(image = image, fallbackText = title, size = size, fallbackIcon = true)
        Text(label, style = MaterialTheme.typography.labelSmall, color = labelColor)
    }
}

@Composable
private fun ChooseContent(
    card: AutoCard,
    body: CardBody.Choose,
    onChoose: (TrackCandidate) -> Unit,
    loadCover: suspend (String, Int) -> android.graphics.Bitmap?,
) {
    val bigPx = with(LocalDensity.current) { BigCoverSize.roundToPx() }
    val current by produceState<ImageBitmap?>(null, card.currentCover) {
        value = card.currentCover?.let { bytes -> withContext(Dispatchers.Default) { decodeSampled(bytes, bigPx) } }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        CoverHero(current, card.current.title, modifier = Modifier.fillMaxWidth()) {
            Text(card.current.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (card.current.artist.isNotBlank()) {
                Text(card.current.artist, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.feature_tageditor_cards_choose_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (body.failed) R.string.feature_tageditor_cards_choose_failed else R.string.feature_tageditor_cards_choose_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (body.loading) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { BoomLoading() }
            } else {
                body.candidates.forEach { candidate ->
                    val thumbPx = with(LocalDensity.current) { 56.dp.roundToPx() }
                    val cover by produceState<ImageBitmap?>(null, candidate.coverUrl) {
                        value = candidate.coverUrl?.let { url -> loadCover(url, thumbPx)?.asImageBitmap() }
                    }
                    ListItem(
                        modifier = Modifier.clickable { onChoose(candidate) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        leadingContent = { BoomArtwork(image = cover, fallbackText = candidate.title, size = 56.dp, fallbackIcon = true) },
                        headlineContent = { Text(candidate.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(
                                listOf(candidate.artist, candidate.album).filter { it.isNotBlank() }.joinToString(" · "),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Text(
                                stringResource(R.string.feature_tageditor_auto_match, (candidate.confidence * 100).toInt()),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        },
                    )
                }
            }
        }
    }
}

private val CardCoverSize = 112.dp

/** Altura da capa grande no topo da carta de escolha (e resolução com que a grande é lida). */
private val BigCoverSize = 360.dp

