// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.library

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Size
import com.boomlistener.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal class MediaStoreLibraryRepository(
    private val context: Context,
) : LibraryRepository {

    private val collator = Collator.getInstance(Locale.forLanguageTag("pt-BR")).apply {
        strength = Collator.PRIMARY // ignora acento e maiúscula ao ordenar
    }

    // Cache de capas: até ~1/8 da memória do app, contado em KB.
    private val artworkCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    // Músicas já conferidas que não têm capa, para não tentar de novo.
    private val noArtwork: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private val changes = MutableStateFlow(0)
    override val version: StateFlow<Int> = changes.asStateFlow()

    private val prefs = context.getSharedPreferences("library_filter", Context.MODE_PRIVATE)
    private val currentFilter = MutableStateFlow(readFilter())
    override val filter: StateFlow<LibraryFilter> = currentFilter.asStateFlow()

    // Música nova baixada, apagada ou alterada por outro app: o MediaStore
    // avisa, e a biblioteca recarrega sozinha (sem precisar fechar o app).
    // Espera o sistema terminar de ler o lote antes de avisar as telas.
    private val mainHandler = Handler(Looper.getMainLooper())
    private val announceChange = Runnable { changes.update { it + 1 } }
    private val mediaObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            mainHandler.removeCallbacks(announceChange)
            mainHandler.postDelayed(announceChange, CHANGE_DEBOUNCE_MS)
        }
    }

    init {
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                mediaObserver,
            )
        }
    }

    override fun setFilter(filter: LibraryFilter) {
        val clean = filter.copy(
            minDurationSeconds = filter.minDurationSeconds.coerceIn(0, LibraryFilter.MAX_MIN_DURATION_SECONDS),
        )
        prefs.edit()
            .putInt(KEY_MIN_DURATION, clean.minDurationSeconds)
            .putBoolean(KEY_ONLY_CHOSEN, clean.onlyChosenFolders)
            .putStringSet(KEY_FOLDERS, clean.folders)
            .apply()
        currentFilter.value = clean
        changes.update { it + 1 }
    }

    private fun readFilter() = LibraryFilter(
        minDurationSeconds = prefs.getInt(KEY_MIN_DURATION, 0),
        onlyChosenFolders = prefs.getBoolean(KEY_ONLY_CHOSEN, false),
        // Cópia: o conjunto devolvido pelo SharedPreferences não pode ser alterado.
        folders = prefs.getStringSet(KEY_FOLDERS, emptySet()).orEmpty().toSet(),
    )

    override suspend fun delete(uris: List<String>): DeleteResult = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext DeleteResult.Done
        val resolver = context.contentResolver
        val parsed = uris.map(Uri::parse)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11+: o sistema mostra o "Apagar?" dele e apaga sozinho se a pessoa aceitar.
            return@withContext runCatching {
                DeleteResult.NeedsConfirmation(MediaStore.createDeleteRequest(resolver, parsed).intentSender, retryAfter = false)
            }.getOrDefault(DeleteResult.Failed)
        }
        try {
            parsed.forEach { resolver.delete(it, null, null) }
            uris.forEach(::notifyChanged)
            DeleteResult.Done
        } catch (denied: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && denied is RecoverableSecurityException) {
                DeleteResult.NeedsConfirmation(denied.userAction.actionIntent.intentSender, retryAfter = true)
            } else {
                DeleteResult.NeedsPermission
            }
        } catch (_: Exception) {
            DeleteResult.Failed
        }
    }

    @Suppress("DEPRECATION") // DATA: só para mostrar onde o arquivo está.
    override suspend fun details(uri: String): SongDetails? = withContext(Dispatchers.IO) {
        val parsed = Uri.parse(uri)
        val base = runCatching {
            context.contentResolver.query(
                parsed,
                arrayOf(
                    MediaStore.Audio.Media.DATA,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.SIZE,
                    MediaStore.Audio.Media.DATE_MODIFIED,
                    MediaStore.Audio.Media.DURATION,
                ),
                null, null, null,
            )?.use { c ->
                if (!c.moveToFirst()) return@use null
                SongDetails(
                    path = c.getStringOrNull(MediaStore.Audio.Media.DATA),
                    fileName = c.getStringOrNull(MediaStore.Audio.Media.DISPLAY_NAME),
                    sizeBytes = c.getLong(c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)).takeIf { it > 0 },
                    modifiedMs = c.getLong(c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)).takeIf { it > 0 }?.times(1000),
                    format = null,
                    durationMs = c.getLong(c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)).takeIf { it > 0 },
                    bitrateKbps = null,
                    sampleRateHz = null,
                )
            }
        }.getOrNull() ?: return@withContext null
        // Formato, taxa de bits e de amostragem vêm do próprio áudio.
        var codec: String? = null
        var sampleRate: Int? = null
        var bitrate: Int? = null
        runCatching {
            val extractor = android.media.MediaExtractor()
            try {
                extractor.setDataSource(context, parsed, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: continue
                    if (!mime.startsWith("audio/")) continue
                    codec = mime
                    if (format.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(android.media.MediaFormat.KEY_BIT_RATE)) {
                        bitrate = format.getInteger(android.media.MediaFormat.KEY_BIT_RATE) / 1000
                    }
                    break
                }
            } finally {
                extractor.release()
            }
        }
        if (bitrate == null) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, parsed)
                    bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.div(1000)
                } finally {
                    retriever.release()
                }
            }
        }
        // Sem a taxa no arquivo: estima pelo tamanho e pela duração.
        val estimated = bitrate ?: estimateBitrateKbps(base.sizeBytes, base.durationMs)
        base.copy(format = codecName(codec), bitrateKbps = estimated, sampleRateHz = sampleRate)
    }

    override suspend fun folders(): List<MusicFolder> =
        groupFolders(queryAll().map { it.folder })

    override fun notifyChanged(trackUri: String) {
        artworkCache.snapshot().keys.filter { it.startsWith("$trackUri@") }.forEach { artworkCache.remove(it) }
        noArtwork.removeAll { it.startsWith("$trackUri@") }
        changes.update { it + 1 }
    }

    override suspend fun getTracks(): List<Track> = withContext(Dispatchers.IO) {
        val filter = currentFilter.value
        val tracks = queryAll()
            .filter { filter.accepts(it.track.durationMs, it.folder) }
            .map { it.track }
        // Até o Android 10 o gênero não vem junto: fica numa tabela à parte.
        val withGenres = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tracks else addLegacyGenres(tracks)
        withGenres.sortedWith { a, b -> collator.compare(a.title, b.title) }
    }

    private fun displayNameOf(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment

    override suspend fun keepExternalCopy(track: Track): Track = withContext(Dispatchers.IO) {
        val parsed = Uri.parse(track.uri)
        val dir = File(context.cacheDir, "external-audio")
        if (parsed.authority == MediaStore.AUTHORITY || (parsed.scheme == "file" && parsed.path.orEmpty().startsWith(dir.path))) {
            return@withContext track
        }
        val target = File(dir, safeCopyName(displayNameOf(parsed), track.uri))
        try {
            dir.mkdirs()
            // Cópias de mais de um dia saem do cache (o Android também limpa o cache sozinho).
            val cutoff = System.currentTimeMillis() - EXTERNAL_COPY_MAX_AGE_MS
            dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
            if (!target.exists()) {
                val input = context.contentResolver.openInputStream(parsed) ?: return@withContext track
                input.use { source -> target.outputStream().use { source.copyTo(it) } }
            }
            target.setLastModified(System.currentTimeMillis())
            track.copy(uri = Uri.fromFile(target).toString())
        } catch (_: Exception) {
            target.delete()
            track
        }
    }

    override suspend fun trackFromUri(uri: String): Track? = withContext(Dispatchers.IO) {
        val parsed = Uri.parse(uri)
        // Já é uma música da biblioteca (endereço do MediaStore): usa a de lá, com as tags e a capa.
        if (parsed.authority == MediaStore.AUTHORITY) {
            val id = runCatching { ContentUris.parseId(parsed) }.getOrNull()
            if (id != null) queryAll().firstOrNull { it.track.id == id }?.let { return@withContext it.track }
        }
        // De outro app (ex.: MiXplorer): o que o arquivo diz de si mesmo.
        val fileName = displayNameOf(parsed)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, parsed)
            fun tag(key: Int) = retriever.extractMetadata(key)?.takeIf { it.isNotBlank() }
            Track(
                id = uri.hashCode().toLong(),
                uri = uri,
                title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: titleFromFileName(fileName) ?: uri.substringAfterLast('/'),
                artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                albumId = 0,
                durationMs = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
                trackNumber = leadingNumber(tag(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)),
                year = leadingNumber(tag(MediaMetadataRetriever.METADATA_KEY_YEAR)),
                dateAddedSeconds = System.currentTimeMillis() / 1000,
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Uma música e a pasta onde ela está. */
    private class Entry(val track: Track, val folder: String?)

    /** Todas as músicas do MediaStore, sem o filtro da biblioteca. */
    @Suppress("DEPRECATION") // DATA: só para saber a pasta; o arquivo é aberto pela URI.
    private suspend fun queryAll(): List<Entry> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATA,
        ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            arrayOf(MediaStore.Audio.Media.GENRE, MediaStore.Audio.Media.RELATIVE_PATH)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(MediaStore.Audio.Media.RELATIVE_PATH)
        } else {
            emptyArray()
        }
        // Todo áudio do aparelho, mesmo o que o arquivo não declara como música (baixado na raiz,
        // por apps de download...). Só ficam de fora toques, notificações e alarmes; áudios de
        // mensagem e afins se escondem com a duração mínima ou as pastas escolhidas (Ajustes → Biblioteca).
        val selection = "${MediaStore.Audio.Media.IS_RINGTONE} = 0 AND " +
            "${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 AND ${MediaStore.Audio.Media.IS_ALARM} = 0"

        val entries = mutableListOf<Entry>()
        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                null,
            )?.use { cursor ->
                val hasRelative = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) >= 0
                while (cursor.moveToNext()) {
                    val folder = parentFolder(
                        dataPath = cursor.getStringOrNull(MediaStore.Audio.Media.DATA),
                        relativePath = if (hasRelative) cursor.getStringOrNull(MediaStore.Audio.Media.RELATIVE_PATH) else null,
                    )
                    entries += Entry(cursor.toTrack(), folder)
                }
            }
        } catch (_: SecurityException) {
            // Sem permissão: a tela já trata esse caso antes de chegar aqui.
        }
        entries
    }

    override suspend fun loadArtwork(trackUri: String, sizePx: Int): Bitmap? {
        // Música de outra pessoa na sala de ouvir junto: a capa veio pela rede e só existe na memória (nunca no cache
        // de "sem capa", porque ela pode chegar depois).
        if (trackUri.startsWith("party:")) {
            return com.boomlistener.core.common.RoomArtwork.get(trackUri)?.let { withContext(Dispatchers.Default) { decodeScaled(it, sizePx) } }
        }
        val key = "$trackUri@$sizePx"
        artworkCache.get(key)?.let { return it }
        if (key in noArtwork) return null

        val bitmap = withContext(Dispatchers.IO) {
            val uri = Uri.parse(trackUri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.authority == MediaStore.AUTHORITY) {
                runCatching {
                    context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
                }.getOrNull()
            } else {
                // Android 9 ou arquivo aberto de outro app ("Abrir com"): a capa que está dentro do arquivo.
                loadEmbeddedArtwork(uri, sizePx)
            }
        }
        if (bitmap != null) artworkCache.put(key, bitmap) else noArtwork += key
        return bitmap
    }

    private fun decodeScaled(bytes: ByteArray, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Lê a capa embutida no próprio arquivo (Android 9 ou anterior, e arquivos de fora da biblioteca). */
    private fun loadEmbeddedArtwork(uri: Uri, sizePx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) {
                sample *= 2
            }
            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    private fun Cursor.toTrack(): Track {
        val id = getLong(getColumnIndexOrThrow(MediaStore.Audio.Media._ID))
        val rawTrack = getIntOrNull(MediaStore.Audio.Media.TRACK)
        return Track(
            id = id,
            uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString(),
            // Sem tag de título: usa o nome do arquivo (sem extensão), que vale em qualquer idioma.
            title = getStringOrNull(MediaStore.Audio.Media.TITLE)?.takeIf { it.isNotBlank() }
                ?: getStringOrNull(MediaStore.Audio.Media.DISPLAY_NAME)?.substringBeforeLast('.')
                ?: "—",
            artist = getStringOrNull(MediaStore.Audio.Media.ARTIST)?.cleanUnknown(),
            album = getStringOrNull(MediaStore.Audio.Media.ALBUM)?.cleanUnknown(),
            albumId = getLong(getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)),
            durationMs = getLong(getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)),
            trackNumber = parseTrackNumber(rawTrack),
            year = getIntOrNull(MediaStore.Audio.Media.YEAR)?.takeIf { it > 0 },
            dateAddedSeconds = getLong(getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)),
            genre = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                getStringOrNull(MediaStore.Audio.Media.GENRE)?.let(::cleanGenre)
            } else {
                null
            },
        )
    }

    /** Android 8 a 10: lê a tabela de gêneros e marca cada música. */
    @Suppress("DEPRECATION")
    private fun addLegacyGenres(tracks: List<Track>): List<Track> {
        val genreById = HashMap<Long, String>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME),
                null, null, null,
            )?.use { genres ->
                while (genres.moveToNext()) {
                    val genreId = genres.getLong(0)
                    val name = genres.getString(1)?.let(::cleanGenre) ?: continue
                    context.contentResolver.query(
                        MediaStore.Audio.Genres.Members.getContentUri("external", genreId),
                        arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID),
                        null, null, null,
                    )?.use { members ->
                        while (members.moveToNext()) genreById.putIfAbsent(members.getLong(0), name)
                    }
                }
            }
        }
        if (genreById.isEmpty()) return tracks
        return tracks.map { track -> genreById[track.id]?.let { track.copy(genre = it) } ?: track }
    }

    private fun Cursor.getStringOrNull(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun Cursor.getIntOrNull(column: String): Int? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getInt(index)
    }

    private fun String.cleanUnknown(): String? = cleanUnknownTag(this)
}

private const val CHANGE_DEBOUNCE_MS = 1_500L
private const val EXTERNAL_COPY_MAX_AGE_MS = 24 * 60 * 60 * 1000L
private const val KEY_MIN_DURATION = "min_duration_s"
private const val KEY_ONLY_CHOSEN = "only_chosen_folders"
private const val KEY_FOLDERS = "folders"

/** Tipo do áudio → nome conhecido ("audio/mp4a-latm" → "AAC"). */
internal fun codecName(mime: String?): String? = when (mime?.lowercase()) {
    null -> null
    "audio/mp4a-latm", "audio/aac" -> "AAC"
    "audio/mpeg", "audio/mpeg-l2" -> "MP3"
    "audio/flac" -> "FLAC"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/raw" -> "PCM (WAV)"
    "audio/alac" -> "ALAC"
    "audio/ac3" -> "AC-3"
    "audio/eac3" -> "E-AC-3"
    "audio/amr-wb" -> "AMR-WB"
    "audio/3gpp" -> "AMR"
    else -> mime.removePrefix("audio/").uppercase()
}

/** Taxa de bits média, pelo tamanho do arquivo e a duração (kb/s). */
internal fun estimateBitrateKbps(sizeBytes: Long?, durationMs: Long?): Int? {
    if (sizeBytes == null || durationMs == null || durationMs <= 0) return null
    return (sizeBytes * 8 / durationMs).toInt().takeIf { it > 0 }
}

/** O MediaStore guarda o disco junto com a faixa: 1005 = disco 1, faixa 5. */
internal fun parseTrackNumber(raw: Int?): Int? = raw?.let { it % 1000 }?.takeIf { it > 0 }

/** O Android usa "<unknown>" quando o arquivo não tem a tag. */
internal fun cleanUnknownTag(value: String): String? =
    value.takeIf { it.isNotBlank() && it != "<unknown>" }

/** Gênero da tag: sem espaços sobrando; vazio ou "<unknown>" vira null. */
internal fun cleanGenre(raw: String): String? = cleanUnknownTag(raw.trim())
