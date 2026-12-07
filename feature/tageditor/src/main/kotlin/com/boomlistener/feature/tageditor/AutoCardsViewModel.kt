// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boomlistener.core.model.Lyrics
import com.boomlistener.core.model.TrackTags
import com.boomlistener.core.player.PlaybackController
import com.boomlistener.data.deezer.DeezerRepository
import com.boomlistener.data.deezer.LocalTrackInfo
import com.boomlistener.data.deezer.TrackCandidate
import com.boomlistener.data.lastfm.LastfmRepository
import com.boomlistener.data.library.LibraryRepository
import com.boomlistener.data.lyrics.LyricsQuery
import com.boomlistener.data.lyrics.LyricsRepository
import com.boomlistener.data.lyrics.LyricsResult
import com.boomlistener.data.musicbrainz.MusicBrainzRepository
import com.boomlistener.data.tags.CoverEdit
import com.boomlistener.data.tags.TagsReadResult
import com.boomlistener.data.tags.TagsRepository
import com.boomlistener.data.tags.TagsWriteResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Quantas cartas ficam prontas à frente da que está na tela (a próxima já espera quando você decide). */
private const val PREFETCH = 4

/** Falhas de rede seguidas que mostram "sem conexão" e param de procurar. */
private const val OFFLINE_AFTER = 3

/** O que há numa carta. */
internal sealed interface CardBody {
    /** Pronta: [proposal] são as tags oficiais; [lyrics] a letra sincronizada achada (ou null). */
    class Ready(val proposal: Proposal, val lyrics: Lyrics?) : CardBody

    /** Dúvida: a pessoa escolhe uma opção (ou deixa para depois). [loading] enquanto busca a escolhida. */
    class Choose(val candidates: List<TrackCandidate>, val loading: Boolean = false, val failed: Boolean = false) : CardBody
}

/** Uma música no monte: o que o arquivo tem hoje e o que foi achado. */
internal class AutoCard(
    val uri: String,
    val current: TrackTags,
    val currentCover: ByteArray?,
    val durationMs: Long,
    val body: CardBody,
) {
    /** A carta como será gravada com [fillOnly]: tags novas, capa nova (ou null) e se há algo a mudar. */
    fun outcome(fillOnly: Boolean): CardOutcome? {
        val ready = body as? CardBody.Ready ?: return null
        val merged = mergedTags(current, ready.proposal.official, fillOnly)
        val lyrics = lyricsToWrite(current.lyrics, ready.lyrics, fillOnly)
        val tags = if (lyrics != null) merged.copy(lyrics = lyrics) else merged
        val cover = coverToWrite(currentCover, ready.proposal.cover, fillOnly)
        return CardOutcome(tags, cover, changesOf(current, tags), lyrics != null)
    }
}

internal class CardOutcome(
    val tags: TrackTags,
    val cover: ByteArray?,
    val changes: List<FieldChange>,
    val lyricsFound: Boolean,
) {
    val hasChanges: Boolean get() = changes.isNotEmpty() || cover != null || lyricsFound
}

/** O que a pessoa aceitou e ainda não foi gravado no arquivo. */
internal class AcceptedEdit(val uri: String, val tags: TrackTags, val cover: ByteArray?, val previous: TrackTags)

internal enum class Decision { Accepted, Skipped, Nothing }

private class Decided(val card: AutoCard, val decision: Decision)

internal data class AutoCardsState(
    val fillOnly: Boolean = true,
    /** As cartas prontas, a da frente primeiro. */
    val deck: List<AutoCard> = emptyList(),
    /** Ainda procurando as próximas músicas. */
    val preparing: Boolean = true,
    val offline: Boolean = false,
    val total: Int = 0,
    /** Quantas músicas já passaram pela mão (aceitas, deixadas para depois ou sem nada a mudar). */
    val decided: Int = 0,
    val accepted: Int = 0,
    val skipped: Int = 0,
    val noResult: Int = 0,
    val alreadyRight: Int = 0,
    val canUndo: Boolean = false,
    val writing: Boolean = false,
    val saved: Int = 0,
    val saveFailed: Int = 0,
) {
    /** Acabou: nada mais a mostrar nem a procurar. */
    val finished: Boolean get() = !preparing && deck.isEmpty()
}

internal sealed interface AutoCardsEvent {
    /** Mostrar a caixa do sistema que pede para gravar (e chamar [AutoCardsViewModel.onAccessResult]). */
    class AskAccess(val request: IntentSender) : AutoCardsEvent
    data object AskStorage : AutoCardsEvent
    data object Denied : AutoCardsEvent

    /** A gravação em lote terminou. */
    class Written(val saved: Int, val failed: Int) : AutoCardsEvent
}

/**
 * Cartas automáticas (Escaneamento de tags): procura as músicas uma a uma, com as próximas já prontas, e
 * deixa aceitar (direita) ou deixar para depois (esquerda). Aceitar não grava: as aceitas ficam juntas e
 * [commit] grava todas de uma vez, com uma só confirmação do Android (onde ele permite). Nada é gravado sem
 * a pessoa pedir.
 */
internal class AutoCardsViewModel(
    private val songs: List<AuditSong>,
    private val tags: TagsRepository,
    private val library: LibraryRepository,
    private val deezer: DeezerRepository,
    lastfm: LastfmRepository,
    private val player: PlaybackController,
    musicBrainz: MusicBrainzRepository? = null,
    private val lyricsRepository: LyricsRepository? = null,
) : ViewModel() {

    /** Capa de uma opção (vem da internet; só para mostrar na carta). */
    suspend fun remoteCover(url: String, sizePx: Int): android.graphics.Bitmap? = deezer.image(url, sizePx)

    private val finder = TagFinder(deezer, lastfm, musicBrainz)

    private val _state = MutableStateFlow(AutoCardsState(total = songs.size))
    val state: StateFlow<AutoCardsState> = _state.asStateFlow()

    private val _events = Channel<AutoCardsEvent>(Channel.BUFFERED)
    val events: Flow<AutoCardsEvent> = _events.receiveAsFlow()

    private val history = ArrayList<Decided>()
    private val accepted = LinkedHashMap<String, AcceptedEdit>()
    private val skippedUris = LinkedHashSet<String>()
    private var writeQueue = ArrayDeque<AcceptedEdit>()
    private var savedNow = 0
    private var failedNow = 0
    private var prepareJob: Job? = null

    init {
        prepare()
    }

    /** As músicas deixadas para corrigir à mão (na ordem em que foram deixadas). */
    fun skippedList(): List<String> = skippedUris.toList()

    // ---- Procurar -----------------------------------------------------------

    private fun prepare() {
        prepareJob = viewModelScope.launch {
            var failures = 0
            for (song in songs) {
                // Espera haver lugar no monte (as próximas cartas ficam prontas, sem exagerar).
                _state.first { it.deck.size < PREFETCH }
                val read = tags.read(song.uri) as? TagsReadResult.Found
                if (read == null) {
                    _state.update { it.copy(noResult = it.noResult + 1) }
                    continue
                }
                val local = LocalTrackInfo(
                    title = read.tags.title.ifBlank { song.title },
                    artist = read.tags.artist.ifBlank { song.artist.orEmpty() }.ifBlank { null },
                    album = read.tags.album.ifBlank { null },
                    durationMs = read.durationMs,
                )
                when (val found = finder.find(local)) {
                    is FindResult.Clear -> {
                        failures = 0
                        val proposal = finder.propose(found.best, found.all)
                        if (proposal == null) {
                            failures++
                        } else {
                            val lyrics = fetchLyrics(read.tags, proposal, read.durationMs)
                            val card = AutoCard(song.uri, read.tags, read.cover, read.durationMs, CardBody.Ready(proposal, lyrics))
                            // Nada a mudar mesmo com "substituir": nem aparece. Com "só preencher" aparece só se algo falta.
                            if (card.outcome(_state.value.fillOnly)?.hasChanges == true) push(card)
                            else _state.update { it.copy(alreadyRight = it.alreadyRight + 1) }
                        }
                    }
                    is FindResult.Unsure -> {
                        failures = 0
                        push(AutoCard(song.uri, read.tags, read.cover, read.durationMs, CardBody.Choose(found.candidates)))
                    }
                    FindResult.NotFound -> {
                        failures = 0
                        _state.update { it.copy(noResult = it.noResult + 1) }
                    }
                    FindResult.Failed -> failures++
                }
                if (failures >= OFFLINE_AFTER) {
                    _state.update { it.copy(offline = true) }
                    break
                }
            }
            _state.update { it.copy(preparing = false) }
        }
    }

    private fun push(card: AutoCard) {
        _state.update { it.copy(deck = it.deck + card) }
    }

    private suspend fun fetchLyrics(current: TrackTags, proposal: Proposal, durationMs: Long): Lyrics? {
        val repository = lyricsRepository ?: return null
        val official = proposal.official
        val title = official.title.ifBlank { current.title }
        if (title.isBlank()) return null
        val query = LyricsQuery(
            title = title,
            artist = official.artist.ifBlank { current.artist }.ifBlank { null },
            album = official.album.ifBlank { current.album }.ifBlank { null },
            durationMs = durationMs,
        )
        return (repository.getLyrics(query) as? LyricsResult.Found)?.lyrics
    }

    // ---- Decidir ------------------------------------------------------------

    fun setFillOnly(value: Boolean) {
        _state.update { it.copy(fillOnly = value) }
    }

    /** Direita: aceita as tags da carta da frente (só se ela está pronta). Ainda não grava. */
    fun accept() {
        val card = _state.value.deck.firstOrNull() ?: return
        val outcome = card.outcome(_state.value.fillOnly) ?: return
        if (outcome.hasChanges) {
            accepted[card.uri] = AcceptedEdit(card.uri, outcome.tags, outcome.cover, card.current)
            decide(card, Decision.Accepted)
        } else {
            decide(card, Decision.Nothing)
        }
    }

    /** Esquerda: deixa a carta da frente para corrigir à mão depois. */
    fun skip() {
        val card = _state.value.deck.firstOrNull() ?: return
        skippedUris += card.uri
        decide(card, Decision.Skipped)
    }

    private fun decide(card: AutoCard, decision: Decision) {
        history += Decided(card, decision)
        _state.update {
            it.copy(
                deck = it.deck.drop(1),
                decided = it.decided + 1,
                accepted = accepted.size,
                skipped = skippedUris.size,
                canUndo = true,
            )
        }
    }

    /** Desfaz a última decisão e traz a carta de volta para a frente. */
    fun undo() {
        val last = history.removeLastOrNull() ?: return
        when (last.decision) {
            Decision.Accepted -> accepted.remove(last.card.uri)
            Decision.Skipped -> skippedUris.remove(last.card.uri)
            Decision.Nothing -> {}
        }
        _state.update {
            it.copy(
                deck = listOf(last.card) + it.deck,
                decided = it.decided - 1,
                accepted = accepted.size,
                skipped = skippedUris.size,
                canUndo = history.isNotEmpty(),
            )
        }
    }

    /** Numa carta com dúvida: a pessoa escolheu uma opção; busca as tags dela e a carta fica pronta. */
    fun choose(candidate: TrackCandidate) {
        val card = _state.value.deck.firstOrNull() ?: return
        val choose = card.body as? CardBody.Choose ?: return
        if (choose.loading) return
        replaceFront(card, CardBody.Choose(choose.candidates, loading = true))
        viewModelScope.launch {
            val proposal = finder.propose(candidate, choose.candidates)
            val front = _state.value.deck.firstOrNull { it.uri == card.uri } ?: return@launch
            if (proposal == null) {
                replaceFront(front, CardBody.Choose(choose.candidates, failed = true))
                return@launch
            }
            val lyrics = fetchLyrics(card.current, proposal, card.durationMs)
            val ready = AutoCard(card.uri, card.current, card.currentCover, card.durationMs, CardBody.Ready(proposal, lyrics))
            _state.update { s -> s.copy(deck = s.deck.map { if (it.uri == card.uri) ready else it }) }
        }
    }

    private fun replaceFront(card: AutoCard, body: CardBody) {
        val next = AutoCard(card.uri, card.current, card.currentCover, card.durationMs, body)
        _state.update { s -> s.copy(deck = s.deck.map { if (it.uri == card.uri) next else it }) }
    }

    // ---- Gravar -------------------------------------------------------------

    /** Grava de uma vez tudo o que foi aceito (uma confirmação do Android para o grupo, onde existe). */
    fun commit() {
        if (_state.value.writing || accepted.isEmpty()) return
        writeQueue = ArrayDeque(accepted.values)
        savedNow = 0
        failedNow = 0
        _state.update { it.copy(writing = true) }
        viewModelScope.launch {
            val request = tags.requestWriteAccess(writeQueue.map { it.uri })
            if (request != null) _events.send(AutoCardsEvent.AskAccess(request)) else continueWriting()
        }
    }

    /** A pessoa respondeu à caixa do sistema (ou à permissão de armazenamento no Android 8 e 9). */
    fun onAccessResult(granted: Boolean) {
        if (granted) {
            continueWriting()
        } else {
            _state.update { it.copy(writing = false) }
            viewModelScope.launch { _events.send(AutoCardsEvent.Denied) }
        }
    }

    private fun continueWriting() {
        viewModelScope.launch {
            while (writeQueue.isNotEmpty()) {
                val edit = writeQueue.first()
                val cover = edit.cover?.let { CoverEdit.Replace(it) } ?: CoverEdit.Keep
                when (val result = tags.write(edit.uri, edit.tags, cover)) {
                    TagsWriteResult.Success -> {
                        writeQueue.removeFirst()
                        accepted.remove(edit.uri)
                        savedNow++
                        library.notifyChanged(edit.uri)
                        player.updateTrackInfo(
                            uri = edit.uri,
                            title = edit.tags.title.ifBlank { edit.previous.title },
                            artist = edit.tags.artist.ifBlank { null },
                            album = edit.tags.album.ifBlank { null },
                        )
                        AutoCardsSession.markWritten(listOf(edit.uri))
                    }
                    is TagsWriteResult.NeedsPermission -> {
                        _events.send(AutoCardsEvent.AskAccess(result.request))
                        return@launch // volta em onAccessResult, na mesma música
                    }
                    TagsWriteResult.NeedsStoragePermission -> {
                        _events.send(AutoCardsEvent.AskStorage)
                        return@launch
                    }
                    TagsWriteResult.Failed -> {
                        writeQueue.removeFirst()
                        accepted.remove(edit.uri)
                        failedNow++
                    }
                }
            }
            _state.update { it.copy(writing = false, accepted = accepted.size, saved = it.saved + savedNow, saveFailed = it.saveFailed + failedNow) }
            _events.send(AutoCardsEvent.Written(savedNow, failedNow))
        }
    }

    override fun onCleared() {
        prepareJob?.cancel()
    }
}
