// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.deezer

import com.boomlistener.core.common.normalizedForSearch
import com.boomlistener.core.model.Release
import kotlin.math.abs

/*
 * Tags automáticas: decidir qual resultado do Deezer é a música do arquivo.
 * Puro Kotlin e testado, porque errar aqui grava a tag errada no arquivo.
 */

/** Uma música encontrada no Deezer que pode ser a do arquivo. */
data class TrackCandidate(
    val trackId: Long,
    val albumId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val coverUrl: String?,
    val durationMs: Long,
    val link: String?,
    /** De 0 a 1: o quanto bate com o que está no arquivo. */
    val confidence: Float = 0f,
    /** Posição e total de faixas no álbum, e o ano (0 / vazio quando a fonte não diz). */
    val trackNumber: Int = 0,
    val trackTotal: Int = 0,
    val year: String = "",
    /** Tipo do lançamento (`record_type` do Deezer: album, ep, single, compile); vazio = não se sabe. */
    val albumType: String = "",
)

/** O que já se sabe da música pelo arquivo (pode estar errado ou faltando). */
data class LocalTrackInfo(
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    /** Outros sinais do arquivo, quando ele os tem (vazio/0 = não tem). */
    val year: String = "",
    val trackNumber: Int = 0,
    val trackTotal: Int = 0,
    /** Álbuns do Deezer já escolhidos para outras músicas do mesmo álbum local: desempatam a favor deles. */
    val likelyAlbumIds: Set<Long> = emptySet(),
)

private val FEAT_IN_TITLE = Regex("""\s*[(\[]\s*(feat\.?|ft\.?|featuring|with|part\.?)\s[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
private val EXTRA_IN_TITLE = Regex("""\s*[(\[][^)\]]*(official|audio|video|lyric|clipe|visualizer|hq|hd)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
private val TRACK_NUMBER_PREFIX = Regex("""^\d{1,3}\s*[-._)]\s*""")
// Hashtags no título ("Do Tha Thing #JerseyClub"): o Deezer não tem.
private val HASHTAG = Regex("""\s+#\p{L}\S*""")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")

/**
 * Título comparável: sem "(feat. Fulano)", "[Official Video]", número de
 * faixa no começo ("03 - "), hashtags, acentos, maiúsculas e pontuação.
 */
fun comparableSongTitle(title: String): String =
    title.replace(FEAT_IN_TITLE, "")
        .replace(EXTRA_IN_TITLE, "")
        .replace(TRACK_NUMBER_PREFIX, "")
        .replace(HASHTAG, "")
        .normalizedForSearch()
        .replace(NON_WORD, " ")
        .trim()

/** Título para mandar na busca (sem os enfeites, mas com acentos). */
fun searchableSongTitle(title: String): String =
    title.replace(FEAT_IN_TITLE, "").replace(EXTRA_IN_TITLE, "").replace(TRACK_NUMBER_PREFIX, "").replace(HASHTAG, "").trim()

private fun words(text: String): Set<String> = text.split(' ').filter { it.isNotBlank() }.toSet()

/** 1 = igual; 0 = nada a ver. */
internal fun titleSimilarity(local: String, remote: String): Float {
    val a = comparableSongTitle(local)
    val b = comparableSongTitle(remote)
    if (a.isEmpty() || b.isEmpty()) return 0f
    if (a == b) return 1f
    // "Açaí" x "Açaí (Ao Vivo)": uma contém a outra.
    val remoteWithoutVersion = comparableSongTitle(comparableTitle(remote))
    if (a == remoteWithoutVersion) return 0.9f
    if (b.startsWith(a) || a.startsWith(b)) return 0.75f
    val wa = words(a)
    val wb = words(b)
    val common = wa.intersect(wb).size.toFloat()
    return common / (wa.size + wb.size - common)
}

internal fun artistSimilarity(local: String?, remote: String): Float {
    if (local.isNullOrBlank()) return 0.5f // sem artista no arquivo: não dá para conferir
    val a = primaryArtistName(local).normalizedForSearch()
    val b = primaryArtistName(remote).normalizedForSearch()
    return when {
        a == b -> 1f
        // "Anitta & J Balvin" x "Anitta"; "Djavan" x "Djavan e Caetano".
        a.startsWith(b) || b.startsWith(a) -> 0.7f
        // Vários artistas: "Salako, Ziahfyah y ELHAE" x "ELHAE" (no Deezer o
        // principal pode ser qualquer um deles).
        splitArtistNames(local).map { it.normalizedForSearch() }
            .intersect(splitArtistNames(remote).map { it.normalizedForSearch() }.toSet())
            .isNotEmpty() -> 0.8f
        else -> 0f
    }
}

internal fun durationSimilarity(localMs: Long, remoteMs: Long): Float {
    if (localMs <= 0 || remoteMs <= 0) return 0.5f
    val gap = abs(localMs - remoteMs)
    return when {
        gap <= 3_000 -> 1f
        gap <= 8_000 -> 0.6f
        gap <= 20_000 -> 0.25f
        else -> 0f // outra versão (ao vivo, remix, edit de rádio…)
    }
}

/**
 * Confiança de 0 a 1 de que [candidate] é a música do arquivo: média ponderada
 * só dos sinais que existem dos dois lados (título, artista, duração, álbum,
 * ano, número e total de faixas), sem corte em 1. Uma duração muito diferente
 * ainda multiplica o resultado (ideia do Picard: `length_mismatch_penalty`).
 */
fun matchConfidence(local: LocalTrackInfo, candidate: TrackCandidate): Float {
    val title = titleSimilarity(local.title, candidate.title)
    val artist = artistSimilarity(local.artist, candidate.artist)
    // Artista diferente quase nunca é a mesma música (homônimos de título).
    if (!local.artist.isNullOrBlank() && artist == 0f) return (0.2f * title).coerceAtMost(0.2f)
    // Título com quase nada em comum ("SKY.exe (Slowed)" x "MONTAGEM DEMORA
    // (Slowed)") não é a música, mesmo sendo do mesmo artista e com duração parecida.
    if (title < MIN_TITLE_SIMILARITY) return (0.3f * title).coerceAtMost(0.3f)
    var sum = W_TITLE * title
    var weight = W_TITLE
    fun add(w: Float, value: Float) {
        sum += w * value
        weight += w
    }
    if (!local.artist.isNullOrBlank()) add(W_ARTIST, artist)
    val bothDurations = local.durationMs > 0 && candidate.durationMs > 0
    if (bothDurations) add(W_DURATION, durationSimilarity(local.durationMs, candidate.durationMs))
    if (!local.album.isNullOrBlank() && candidate.album.isNotBlank()) {
        add(W_ALBUM, if (comparableTitle(local.album) == comparableTitle(candidate.album)) 1f else 0f)
    }
    val localYear = local.year.take(4)
    val candidateYear = candidate.year.take(4)
    if (localYear.length == 4 && candidateYear.length == 4) {
        val gap = abs((localYear.toIntOrNull() ?: 0) - (candidateYear.toIntOrNull() ?: 0))
        add(W_YEAR, when (gap) { 0 -> 1f; 1 -> 0.6f; else -> 0f })
    }
    if (local.trackNumber > 0 && candidate.trackNumber > 0) add(W_TRACK, if (local.trackNumber == candidate.trackNumber) 1f else 0f)
    if (local.trackTotal > 0 && candidate.trackTotal > 0) add(W_TRACK, if (local.trackTotal == candidate.trackTotal) 1f else 0f)
    val base = sum / weight
    return if (bothDurations) base * durationPenalty(abs(local.durationMs - candidate.durationMs)) else base
}

private const val W_TITLE = 13f
private const val W_ARTIST = 8f
private const val W_DURATION = 6f
private const val W_ALBUM = 5f
private const val W_YEAR = 3f
private const val W_TRACK = 3f

/** 1 até 60 s de diferença; cai em linha reta até 0,3 aos 600 s (como o Picard). */
internal fun durationPenalty(gapMs: Long): Float {
    val gap = gapMs / 1000f
    return when {
        gap <= 60f -> 1f
        gap >= 600f -> 0.3f
        else -> 1f - 0.7f * (gap - 60f) / 540f
    }
}

/** Diferença de confiança abaixo da qual duas opções contam como empatadas (o Picard usa 0,02). */
const val MIN_MARGIN = 0.02f

/** Preferência de tipo de lançamento no desempate: álbum, depois EP, depois o resto, e single por último. */
internal fun albumTypeRank(type: String): Int = when (type.lowercase()) {
    "album" -> 0
    "ep" -> 1
    "compile", "compilation" -> 3
    "single" -> 2
    else -> 1 // não se sabe
}

/** Abaixo disso o título é outro (só uma palavra solta em comum, como "Slowed"). */
internal const val MIN_TITLE_SIMILARITY = 0.4f

/** Confiança mínima para aparecer na lista de opções. */
const val MIN_CONFIDENCE = 0.45f

/** Confiança a partir da qual o app escolhe sozinho (o usuário ainda revisa antes de gravar). */
const val AUTO_PICK_CONFIDENCE = 0.8f

/**
 * Ordena os resultados do mais provável para o menos, sem repetir a mesma
 * música no mesmo álbum, e deixa de fora os que não batem.
 */
fun rankCandidates(local: LocalTrackInfo, candidates: List<TrackCandidate>, limit: Int = 6): List<TrackCandidate> =
    preferTiebreak(
        local,
        candidates
            .map { it.copy(confidence = matchConfidence(local, it)) }
            .filter { it.confidence >= MIN_CONFIDENCE }
            .sortedByDescending { it.confidence }
            .distinctBy { it.albumId to comparableSongTitle(it.title) },
    ).take(limit)

/**
 * Entre os empatados no topo (diferença menor que [MIN_MARGIN]), vem primeiro o
 * álbum que já foi escolhido para outra música do mesmo álbum local e depois o
 * de tipo mais "álbum" (álbum antes de single e coletânea). A confiança não muda.
 */
fun preferTiebreak(local: LocalTrackInfo, sorted: List<TrackCandidate>): List<TrackCandidate> {
    val top = sorted.firstOrNull() ?: return sorted
    val (tied, rest) = sorted.partition { top.confidence - it.confidence < MIN_MARGIN }
    if (tied.size < 2) return sorted
    return tied.sortedWith(
        compareBy<TrackCandidate> { it.albumId !in local.likelyAlbumIds }.thenBy { albumTypeRank(it.albumType) },
    ) + rest
}

/**
 * Há um vencedor claro? O primeiro precisa passar de [AUTO_PICK_CONFIDENCE] e o
 * segundo não pode empatar com ele depois de usar todos os sinais (mesma
 * margem, e nem o álbum já escolhido nem o tipo de lançamento desempatam).
 */
fun hasClearWinner(local: LocalTrackInfo, ranked: List<TrackCandidate>): Boolean {
    val best = ranked.firstOrNull() ?: return false
    if (best.confidence < AUTO_PICK_CONFIDENCE) return false
    val second = ranked.getOrNull(1) ?: return true
    if (best.confidence - second.confidence >= MIN_MARGIN) return true
    val bestKnown = best.albumId in local.likelyAlbumIds
    val secondKnown = second.albumId in local.likelyAlbumIds
    if (bestKnown != secondKnown) return true
    return albumTypeRank(best.albumType) != albumTypeRank(second.albumType)
}

/**
 * Músicas da página do artista no Deezer (as populares dele): é o mesmo
 * lugar onde a página do artista no app encontra a música. Nelas o artista
 * principal pode ser outro (remix, participação), mas a música é do artista
 * que você tem: por isso conta como dele ([artistName]) na comparação.
 */
fun rankArtistTracks(local: LocalTrackInfo, artistName: String, tracks: List<TrackCandidate>, limit: Int = 6): List<TrackCandidate> =
    rankCandidates(local, tracks.map { it.copy(artist = artistName) }, limit)

/**
 * Álbuns do artista onde vale procurar a música: o do arquivo (pelo nome) e
 * os com o nome da própria música ("SKY.exe" para "SKY.exe (Slowed)"). É
 * como a página do artista marca o que você tem.
 */
fun albumsForTrack(local: LocalTrackInfo, releases: List<Release>, limit: Int = 3): List<Release> {
    val album = local.album?.takeIf { it.isNotBlank() }?.let(::comparableTitle)
    val song = comparableSongTitle(local.title)
    return releases.filter { release ->
        val title = comparableTitle(release.title)
        val asSong = comparableSongTitle(release.title)
        (album != null && title == album) || (asSong.isNotEmpty() && (song == asSong || song.startsWith("$asSong ")))
    }.take(limit)
}
