// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.deezer

import com.boomlistener.core.common.OfflineMode
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.boomlistener.core.model.AlbumDetail
import com.boomlistener.core.model.ArtistProfile
import com.boomlistener.core.model.ExternalArtist
import com.boomlistener.core.model.PopularTrack
import com.boomlistener.core.model.Release
import com.boomlistener.core.model.SearchAlbum
import com.boomlistener.core.model.SearchTrack
import com.boomlistener.core.model.ReleaseType
import com.boomlistener.core.model.TagSuggestion
import com.boomlistener.core.model.TrackTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

private const val API = "https://api.deezer.com"
// Respostas da API ficam guardadas por um dia (discografia muda pouco).
private const val JSON_TTL_MS = 24L * 60 * 60 * 1000

internal class HttpDeezerRepository(context: Context) : DeezerRepository {

    private val jsonCache = File(context.cacheDir, "deezer/json").apply { mkdirs() }
    private val imageCache = File(context.cacheDir, "deezer/images").apply { mkdirs() }

    /** Poucas buscas de artista ao mesmo tempo: a rolagem rápida da lista não despeja centenas de pedidos de uma vez. */
    private val searchGate = Semaphore(4)
    private val memoryImages = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024 / 16).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    override suspend fun artistProfile(artistName: String): ProfileResult = withContext(Dispatchers.IO) {
        try {
            val query = URLEncoder.encode(primaryArtistName(artistName), "UTF-8")
            val search = getJson("$API/search/artist?q=$query&limit=10")
            val candidates = search.optJSONArray("data").objects().map { it.toArtist() }
            val artist = pickArtist(artistName, candidates) ?: return@withContext ProfileResult.NotFound

            coroutineScope {
                val details = async { getJson("$API/artist/${artist.id}").toArtist() }
                val top = async { getJson("$API/artist/${artist.id}/top?limit=10") }
                val albums = async { getJson("$API/artist/${artist.id}/albums?limit=200") }
                val related = async { getJson("$API/artist/${artist.id}/related?limit=12") }
                val self = details.await()
                ProfileResult.Found(
                    ArtistProfile(
                        artist = self,
                        topTracks = top.await().optJSONArray("data").objects().map { it.toPopularTrack() },
                        releases = albums.await().optJSONArray("data").objects()
                            .map { it.toRelease() }
                            .sortedByDescending { it.releaseDate.orEmpty() },
                        related = relatedWithoutSelf(related.await().optJSONArray("data").objects().map { it.toArtist() }, self),
                    ),
                )
            }
        } catch (_: Exception) {
            ProfileResult.Failed
        }
    }

    override suspend fun searchArtists(query: String): List<ExternalArtist>? = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        try {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = "$API/search/artist?q=$encoded&limit=25"
            val hasResults = { json: JSONObject -> (json.optJSONArray("data")?.length() ?: 0) > 0 }
            // O que já está no cache não espera na fila: só os pedidos de rede são limitados.
            val json = cachedJson(url, hasResults) ?: searchGate.withPermit { getJson(url, hasResults) }
            val found = json.optJSONArray("data").objects()
                .map { it.toArtist() }
                .filter { it.id > 0 && it.name.isNotBlank() }
            found
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun searchTracks(query: String): List<SearchTrack>? =
        searchObjects("track", query)?.map { it.toSearchTrack() }?.filter { it.id > 0 && it.title.isNotBlank() }

    override suspend fun searchAlbums(query: String): List<SearchAlbum>? =
        searchObjects("album", query)?.map { it.toSearchAlbum() }?.filter { it.id > 0 && it.title.isNotBlank() }

    /** `/search/<kind>`: a lista crua da resposta (com cache), ou null em erro de rede. */
    private suspend fun searchObjects(kind: String, query: String): List<JSONObject>? = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        try {
            val url = "$API/search/$kind?q=${URLEncoder.encode(clean, "UTF-8")}&limit=25"
            val hasResults = { json: JSONObject -> (json.optJSONArray("data")?.length() ?: 0) > 0 }
            val json = cachedJson(url, hasResults) ?: searchGate.withPermit { getJson(url, hasResults) }
            json.optJSONArray("data").objects()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun artistReleases(artistId: Long): ArtistReleasesResult = withContext(Dispatchers.IO) {
        try {
            coroutineScope {
                val artist = async { getJson("$API/artist/$artistId").toArtist() }
                val albums = async { getJson("$API/artist/$artistId/albums?limit=200") }
                ArtistReleasesResult.Found(
                    artist = artist.await(),
                    releases = albums.await().optJSONArray("data").objects()
                        .map { it.toRelease() }
                        .sortedByDescending { it.releaseDate.orEmpty() },
                )
            }
        } catch (_: Exception) {
            ArtistReleasesResult.Failed
        }
    }

    override suspend fun latestReleaseCoverUrl(artistId: Long): String? = withContext(Dispatchers.IO) {
        try {
            val url = "$API/artist/$artistId/albums?limit=200"
            val hasResults = { json: JSONObject -> (json.optJSONArray("data")?.length() ?: 0) > 0 }
            val json = cachedJson(url, hasResults) ?: searchGate.withPermit { getJson(url, hasResults) }
            val cover = json.optJSONArray("data").objects().map { it.toRelease() }
                .maxByOrNull { it.releaseDate.orEmpty() }?.coverUrl
            cover
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun album(albumId: Long): AlbumResult = withContext(Dispatchers.IO) {
        try {
            val json = getJson("$API/album/$albumId")
            val release = json.toRelease()
            val tracks = json.optJSONObject("tracks")?.optJSONArray("data").objects().map { track ->
                // As músicas do álbum vêm sem a capa: usam a do próprio álbum.
                track.toPopularTrack().copy(albumTitle = release.title, coverUrl = release.coverUrl)
            }
            AlbumResult.Found(
                AlbumDetail(
                    release = release,
                    artistName = json.optJSONObject("artist")?.str("name").orEmpty(),
                    tracks = tracks,
                ),
            )
        } catch (_: Exception) {
            AlbumResult.Failed
        }
    }

    override suspend fun searchTrack(local: LocalTrackInfo): TrackSearchResult = withContext(Dispatchers.IO) {
        try {
            val title = searchableSongTitle(local.title)
            // Nome inteiro primeiro e depois cada artista ("Salako, Ziahfyah y
            // ELHAE" → Salako, Ziahfyah, ELHAE): com vários, o Deezer só acha
            // a música pelo nome de um deles.
            val artists = local.artist?.let(::artistSearchNames).orEmpty()
            // Todas as buscas de uma vez (mais rápido que uma depois da outra):
            // a precisa (artista + título) de cada nome e a livre do nome inteiro.
            val queries = artists.map { "artist:\"$it\" track:\"$title\"" } +
                listOfNotNull(artists.firstOrNull(), title).joinToString(" ")
            val candidates = coroutineScope {
                queries.map { query ->
                    async {
                        runCatching {
                            getJson("$API/search?q=" + URLEncoder.encode(query, "UTF-8") + "&limit=25")
                                .optJSONArray("data").objects().map { it.toCandidate() }
                        }
                    }
                }.map { it.await() }
            }
            // Só é falha (sem conexão) se nenhuma busca respondeu.
            if (candidates.all { it.isFailure }) return@withContext TrackSearchResult.Failed
            var ranked = rankCandidates(local, candidates.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.trackId })
            // Sem uma resposta segura na busca: procura também nas músicas da
            // página de cada artista (populares e os álbuns que batem), como a
            // página do artista faz para marcar o que você tem.
            if ((ranked.firstOrNull()?.confidence ?: 0f) < AUTO_PICK_CONFIDENCE && artists.isNotEmpty()) {
                val fromArtists = coroutineScope {
                    artists.map { name -> async { runCatching { searchInArtistTracks(local, name) }.getOrDefault(emptyList()) } }
                        .flatMap { it.await() }
                }
                ranked = preferTiebreak(
                    local,
                    (fromArtists + ranked).sortedByDescending { it.confidence }.distinctBy { it.trackId },
                ).take(6)
            }
            ranked = resolveTie(local, ranked)
            if (ranked.isEmpty()) TrackSearchResult.NotFound else TrackSearchResult.Found(ranked)
        } catch (_: Exception) {
            TrackSearchResult.Failed
        }
    }

    /**
     * Só quando os primeiros empatam (e o álbum já escolhido não resolve): busca o
     * álbum dos empatados (no máximo 3) para saber o tipo (álbum, EP, single…), o
     * ano e o total de faixas, e ordena de novo com tudo isso.
     */
    private suspend fun resolveTie(local: LocalTrackInfo, ranked: List<TrackCandidate>): List<TrackCandidate> {
        val top = ranked.firstOrNull() ?: return ranked
        if (hasClearWinner(local, ranked) || top.confidence < MIN_CONFIDENCE) return ranked
        val tied = ranked.filter { top.confidence - it.confidence < MIN_MARGIN && it.albumType.isEmpty() && it.albumId > 0 }.take(3)
        if (tied.isEmpty() || ranked.count { top.confidence - it.confidence < MIN_MARGIN } < 2) return ranked
        val details = coroutineScope {
            tied.map { c -> async { c.albumId to runCatching { getJson("$API/album/${c.albumId}") }.getOrNull() } }.map { it.await() }
        }.toMap()
        val enriched = ranked.map { c ->
            val album = details[c.albumId] ?: return@map c
            c.copy(
                albumType = album.str("record_type").orEmpty(),
                year = c.year.ifEmpty { album.str("release_date")?.take(4).orEmpty() },
                trackTotal = if (c.trackTotal > 0) c.trackTotal else album.optInt("nb_tracks"),
            )
        }
        // Com os novos sinais (ano, total) a confiança é recalculada e reordenada.
        return rankCandidates(local, enriched, limit = ranked.size.coerceAtLeast(6))
    }

    /** As músicas do artista (achado do mesmo jeito que a página dele), comparadas com o arquivo. */
    private suspend fun searchInArtistTracks(local: LocalTrackInfo, artistName: String): List<TrackCandidate> = coroutineScope {
        val search = getJson("$API/search/artist?q=" + URLEncoder.encode(artistName, "UTF-8") + "&limit=10")
        val found = pickArtist(artistName, search.optJSONArray("data").objects().map { it.toArtist() })
            ?: return@coroutineScope emptyList()
        val topJob = async { getJson("$API/artist/${found.id}/top?limit=100").optJSONArray("data").objects().map { it.toCandidate() } }
        val releases = getJson("$API/artist/${found.id}/albums?limit=200").optJSONArray("data").objects().map { it.toRelease() }
        val fromAlbums = albumsForTrack(local, releases).map { release ->
            async {
                val album = getJson("$API/album/${release.id}")
                val cover = album.str("cover_xl") ?: album.str("cover_big") ?: album.str("cover_medium")
                // As músicas do álbum vêm sem o álbum dentro: completa com o do próprio álbum.
                album.optJSONObject("tracks")?.optJSONArray("data").objects().map { track ->
                    track.toCandidate().copy(
                        albumId = release.id,
                        album = release.title,
                        coverUrl = cover,
                        year = album.str("release_date")?.take(4).orEmpty(),
                        trackTotal = album.optInt("nb_tracks"),
                        albumType = album.str("record_type").orEmpty(),
                    )
                }
            }
        }.flatMap { it.await() }
        rankArtistTracks(local, found.name, fromAlbums + topJob.await())
    }

    override suspend fun trackTags(candidate: TrackCandidate): TrackTagsResult = withContext(Dispatchers.IO) {
        try {
            coroutineScope {
                val trackJob = async { getJson("$API/track/${candidate.trackId}") }
                val albumJob = async { getJson("$API/album/${candidate.albumId}") }
                val track = trackJob.await()
                val album = albumJob.await()
                TrackTagsResult.Found(tagSuggestionOf(track, album, candidate))
            }
        } catch (_: Exception) {
            TrackTagsResult.Failed
        }
    }

    override suspend fun imageBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(imageCache, sha1(url))
            if (!file.exists()) {
                OfflineMode.requireOnline()
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                try {
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                    connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                } finally {
                    connection.disconnect()
                }
            }
            file.readBytes()
        }.getOrNull()
    }

    override suspend fun image(url: String, sizePx: Int): Bitmap? {
        val key = "$url@$sizePx"
        memoryImages.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val file = File(imageCache, sha1(url))
                if (!file.exists()) {
                    OfflineMode.requireOnline()
                    val connection = URL(url).openConnection() as HttpURLConnection
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 15_000
                    try {
                        if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                        connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                    } finally {
                        connection.disconnect()
                    }
                }
                decodeSampled(file, sizePx)?.also { memoryImages.put(key, it) }
            }.getOrNull()
        }
    }

    private fun decodeSampled(file: File, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** GET com cache em arquivo. Erros de rede viram exceção. */
    /**
     * [worthKeeping] diz se a resposta serve para o cache: o que não serve (busca
     * vazia, que pode ser só o Deezer limitando pedidos em rajada) não é guardado
     * nem reaproveitado, e é pedido de novo na próxima vez.
     */
    private fun cachedJson(url: String, worthKeeping: (JSONObject) -> Boolean = { true }): JSONObject? {
        val file = File(jsonCache, sha1(url) + ".json")
        if (!file.exists() || System.currentTimeMillis() - file.lastModified() >= JSON_TTL_MS) return null
        return runCatching { JSONObject(file.readText()) }.getOrNull()?.takeIf(worthKeeping)
    }

    private fun getJson(url: String, worthKeeping: (JSONObject) -> Boolean = { true }): JSONObject {
        val file = File(jsonCache, sha1(url) + ".json")
        cachedJson(url, worthKeeping)?.let { return it }
        OfflineMode.requireOnline()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) { "Deezer ${connection.responseCode}" }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            // O Deezer responde 200 com {"error": …} em alguns erros.
            check(!json.has("error")) { "Deezer: ${json.opt("error")}" }
            if (worthKeeping(json)) runCatching { file.writeText(body) }
            return json
        } finally {
            connection.disconnect()
        }
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

private fun JSONObject.str(name: String): String? = optString(name).takeIf { it.isNotBlank() && it != "null" }

private fun JSONObject.toArtist() = ExternalArtist(
    id = optLong("id"),
    name = optString("name"),
    pictureUrl = listOfNotNull(str("picture_xl"), str("picture_big")).firstOrNull { !isDefaultArtistPicture(it) },
    fans = optLong("nb_fan"),
    link = str("link"),
)

private fun JSONObject.toRelease() = Release(
    id = optLong("id"),
    title = optString("title"),
    type = when (optString("record_type").lowercase()) {
        "single" -> ReleaseType.Single
        "ep" -> ReleaseType.EP
        "compile", "compilation" -> ReleaseType.Compilation
        else -> ReleaseType.Album
    },
    releaseDate = str("release_date"),
    coverUrl = str("cover_big") ?: str("cover_xl") ?: str("cover_medium"),
    link = str("link"),
)

private fun JSONObject.toSearchTrack() = SearchTrack(
    id = optLong("id"),
    title = optString("title"),
    artistName = optJSONObject("artist")?.str("name").orEmpty(),
    albumTitle = optJSONObject("album")?.str("title"),
    coverUrl = optJSONObject("album")?.let { it.str("cover_medium") ?: it.str("cover_big") },
    link = str("link"),
)

private fun JSONObject.toSearchAlbum() = SearchAlbum(
    id = optLong("id"),
    title = optString("title"),
    artistName = optJSONObject("artist")?.str("name").orEmpty(),
    type = when (optString("record_type").lowercase()) {
        "single" -> ReleaseType.Single
        "ep" -> ReleaseType.EP
        "compile", "compilation" -> ReleaseType.Compilation
        else -> ReleaseType.Album
    },
    coverUrl = str("cover_medium") ?: str("cover_big") ?: str("cover_xl"),
    link = str("link"),
)

private fun JSONObject.toPopularTrack() = PopularTrack(
    id = optLong("id"),
    title = optString("title"),
    albumTitle = optJSONObject("album")?.str("title"),
    coverUrl = optJSONObject("album")?.let { it.str("cover_medium") ?: it.str("cover_big") },
    durationMs = optLong("duration") * 1000,
    link = str("link"),
)

private fun JSONObject.toCandidate(): TrackCandidate {
    val album = optJSONObject("album")
    return TrackCandidate(
        trackId = optLong("id"),
        albumId = album?.optLong("id") ?: 0,
        title = optString("title"),
        artist = optJSONObject("artist")?.str("name").orEmpty(),
        album = album?.str("title").orEmpty(),
        coverUrl = album?.let { it.str("cover_xl") ?: it.str("cover_big") ?: it.str("cover_medium") },
        durationMs = optLong("duration") * 1000,
        link = str("link"),
        trackNumber = optInt("track_position"),
    )
}

/**
 * Junta a faixa (/track) e o álbum (/album) do Deezer nas tags do arquivo.
 * O gênero do Deezer é amplo ("Pop", "Rock"); quem chama pode trocar por um
 * mais preciso (votos do MusicBrainz).
 */
internal fun tagSuggestionOf(track: JSONObject, album: JSONObject, candidate: TrackCandidate): TagSuggestion {
    val contributors = track.optJSONArray("contributors").objects()
    fun namesWithRole(role: String) = contributors
        .filter { it.optString("role").equals(role, ignoreCase = true) }
        .mapNotNull { it.str("name") }
        .distinct()
    val mainArtists = namesWithRole("Main")
    val title = track.str("title") ?: candidate.title
    val artist = joinArtists(
        main = mainArtists.ifEmpty { listOfNotNull(track.optJSONObject("artist")?.str("name") ?: candidate.artist) },
        featured = namesWithRole("Featured") - mainArtists.toSet(),
        title = title,
    )
    val releaseDate = album.str("release_date") ?: track.str("release_date")
    val genre = album.optJSONObject("genres")?.optJSONArray("data").objects()
        .firstNotNullOfOrNull { it.str("name") }
        .orEmpty()
    val trackNumber = track.optInt("track_position").takeIf { it > 0 }?.toString().orEmpty()
    val discNumber = track.optInt("disk_number").takeIf { it > 0 }?.toString().orEmpty()
    val totalTracks = album.optInt("nb_tracks").takeIf { it > 0 }?.toString().orEmpty()
    return TagSuggestion(
        tags = TrackTags(
            title = title,
            artist = artist,
            album = album.str("title") ?: candidate.album,
            albumArtist = album.optJSONObject("artist")?.str("name").orEmpty(),
            year = releaseDate?.take(4).orEmpty(),
            genre = genre,
            trackNumber = trackNumber,
            trackTotal = if (trackNumber.isEmpty()) "" else totalTracks,
            discNumber = discNumber,
        ),
        coverUrl = album.str("cover_xl") ?: album.str("cover_big") ?: candidate.coverUrl,
        durationMs = track.optLong("duration") * 1000,
        confidence = candidate.confidence,
        source = "Deezer",
        link = track.str("link") ?: candidate.link,
    )
}
