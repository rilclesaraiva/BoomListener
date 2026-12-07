// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.tageditor

import com.boomlistener.core.model.TrackTags
import com.boomlistener.data.deezer.AUTO_PICK_CONFIDENCE
import com.boomlistener.data.deezer.DeezerRepository
import com.boomlistener.data.deezer.LocalTrackInfo
import com.boomlistener.data.deezer.TrackCandidate
import com.boomlistener.data.deezer.TrackSearchResult
import com.boomlistener.data.deezer.TrackTagsResult
import com.boomlistener.data.deezer.artistSearchNames
import com.boomlistener.data.deezer.rankCandidates
import com.boomlistener.data.deezer.splitArtistNames
import com.boomlistener.data.lastfm.LastfmRepository
import com.boomlistener.data.lastfm.pickGenre
import com.boomlistener.data.musicbrainz.MbRecording
import com.boomlistener.data.musicbrainz.MbSearchResult
import com.boomlistener.data.musicbrainz.MusicBrainzRepository
import com.boomlistener.data.musicbrainz.musicBrainzKey
import com.boomlistener.data.musicbrainz.toTagSuggestion
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Resultado da busca de uma música nas fontes (Deezer, depois MusicBrainz). */
internal sealed interface FindResult {
    /** Um resultado claro: [best] bate com folga; [all] são todas as opções, a melhor primeiro. */
    class Clear(val best: TrackCandidate, val all: List<TrackCandidate>) : FindResult

    /** Dúvida entre várias opções: a pessoa escolhe. */
    class Unsure(val candidates: List<TrackCandidate>) : FindResult
    data object NotFound : FindResult

    /** Nenhuma fonte respondeu (sem internet ou fora do ar). */
    data object Failed : FindResult
}

/** As tags oficiais de uma opção escolhida, com o gênero do Last.fm e a capa já baixada. */
internal class Proposal(
    val candidate: TrackCandidate,
    /** As outras opções (para trocar a escolhida). */
    val others: List<TrackCandidate>,
    val official: TrackTags,
    val cover: ByteArray?,
)

/**
 * A busca das tags automáticas, fora do editor para que ele e as cartas usem o mesmo caminho:
 * Deezer; o MusicBrainz quando o Deezer não acha; gênero do Last.fm (mais preciso); capa do Cover Art
 * Archive ou do Deezer. Não grava nada e não guarda estado da tela (só quais opções vieram do MusicBrainz).
 */
internal class TagFinder(
    private val deezer: DeezerRepository,
    private val lastfm: LastfmRepository,
    private val musicBrainz: MusicBrainzRepository? = null,
) {
    // Opções que vieram do MusicBrainz (pelo trackId da opção).
    private val fromMusicBrainz = mutableMapOf<Long, MbRecording>()

    /** Procura a música. Resultado claro vira [FindResult.Clear]; com dúvida, [FindResult.Unsure]. */
    suspend fun find(local: LocalTrackInfo): FindResult = when (val result = deezer.searchTrack(local)) {
        is TrackSearchResult.Found -> classify(result.candidates)
        TrackSearchResult.NotFound -> searchMusicBrainz(local, deezerFailed = false)
        TrackSearchResult.Failed -> searchMusicBrainz(local, deezerFailed = true)
    }

    private fun classify(candidates: List<TrackCandidate>): FindResult {
        val best = candidates.first()
        val runnerUp = candidates.getOrNull(1)
        val clearWinner = best.confidence >= AUTO_PICK_CONFIDENCE &&
            (runnerUp == null || best.confidence - runnerUp.confidence >= 0.1f)
        return if (clearWinner) FindResult.Clear(best, candidates) else FindResult.Unsure(candidates)
    }

    /**
     * O Deezer não achou: tenta no MusicBrainz, com as mesmas regras de
     * comparação. Só é "sem conexão" se nenhum dos dois respondeu.
     */
    private suspend fun searchMusicBrainz(local: LocalTrackInfo, deezerFailed: Boolean): FindResult {
        // Com vários artistas, o nome inteiro primeiro e, sem nada, cada um deles.
        val names = local.artist?.let(::artistSearchNames).orEmpty().ifEmpty { listOf(null) }
        var result: MbSearchResult? = null
        for (name in names) {
            result = musicBrainz?.searchRecordings(local.title, name) ?: break
            if (result is MbSearchResult.Found) break
        }
        val candidates = (result as? MbSearchResult.Found)?.recordings.orEmpty().map { recording ->
            val candidate = TrackCandidate(
                trackId = musicBrainzKey(recording.recordingId),
                albumId = musicBrainzKey(recording.releaseGroupId ?: recording.releaseId ?: recording.recordingId),
                title = recording.title,
                artist = recording.artist,
                album = recording.album,
                coverUrl = recording.thumbnailUrl,
                durationMs = recording.durationMs,
                link = recording.link,
            )
            fromMusicBrainz[candidate.trackId] = recording
            candidate
        }.let { rankCandidates(local, it) }
        return when {
            candidates.isNotEmpty() -> classify(candidates)
            deezerFailed && (result == null || result == MbSearchResult.Failed) -> FindResult.Failed
            else -> FindResult.NotFound
        }
    }

    /**
     * As tags oficiais de [candidate] (as opções [all] vêm junto para poder trocar). Null se a fonte
     * não respondeu.
     */
    suspend fun propose(candidate: TrackCandidate, all: List<TrackCandidate>): Proposal? {
        val fromMb = fromMusicBrainz[candidate.trackId]
        val suggestion = if (fromMb != null) {
            fromMb.toTagSuggestion(candidate.confidence)
        } else {
            when (val result = deezer.trackTags(candidate)) {
                is TrackTagsResult.Found -> result.suggestion
                TrackTagsResult.Failed -> return null
            }
        }
        val official = suggestion.tags
        // Gênero e capa ao mesmo tempo (mais rápido que um depois do outro).
        val (lastfmGenre, coverBytes) = coroutineScope {
            // Gênero: o do Last.fm é mais preciso ("Math Rock" em vez de "Rock"),
            // procurado pelo primeiro artista (com vários, o Last.fm não acha).
            val genre = async {
                val firstArtist = splitArtistNames(official.artist).firstOrNull() ?: official.artist
                pickGenre(lastfm.trackTags(firstArtist, official.title), firstArtist)
            }
            // Capa: a do Cover Art Archive (lançamento, ou o álbum em qualquer edição) ou a do Deezer.
            val cover = async {
                if (fromMb != null) musicBrainz?.coverBytes(fromMb) else suggestion.coverUrl?.let { deezer.imageBytes(it) }
            }
            genre.await() to cover.await()
        }
        return Proposal(
            candidate = candidate,
            others = all.filter { it.trackId != candidate.trackId },
            official = official.copy(genre = lastfmGenre ?: official.genre),
            cover = coverBytes,
        )
    }
}
