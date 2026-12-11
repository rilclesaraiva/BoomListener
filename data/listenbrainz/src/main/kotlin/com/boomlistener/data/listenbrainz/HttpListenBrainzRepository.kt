// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.listenbrainz

import android.content.Context
import com.boomlistener.core.common.OfflineMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val API_URL = "https://api.listenbrainz.org/1"
private const val SIMILAR_URL = "https://labs.api.listenbrainz.org/similar-artists/json"

// O único conjunto de dados que o Labs mantém no ar para "artistas parecidos".
private const val SIMILAR_ALGORITHM = "session_based_days_9000_session_300_contribution_5_threshold_15_limit_50_skip_30"
private const val USER_AGENT = "BoomListener ( https://github.com/rilclesaraiva/BoomListener )"

internal class HttpListenBrainzRepository(context: Context) : ListenBrainzRepository {
    // noBackupFilesDir: nem o token nem a fila entram no backup automático do Android.
    private val dir = File(context.noBackupFilesDir, "listenbrainz").apply { mkdirs() }
    private val tokenFile = File(dir, "token")
    private val userFile = File(dir, "user")
    private val pendingFile = File(dir, "pending.json")
    private val mutex = Mutex()
    private val appVersion = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "0"

    private val state = MutableStateFlow(readAccount())
    override val account: StateFlow<ListenBrainzAccount?> = state.asStateFlow()

    private fun readAccount(): ListenBrainzAccount? {
        if (!tokenFile.exists()) return null
        val user = runCatching { userFile.readText().trim() }.getOrDefault("")
        return ListenBrainzAccount(user)
    }

    override suspend fun verify(token: String): ConnectResult = withContext(Dispatchers.IO) { validate(token.trim()) }

    override suspend fun connect(token: String): ConnectResult = withContext(Dispatchers.IO) {
        val clean = token.trim()
        val result = validate(clean)
        if (result is ConnectResult.Connected) {
            mutex.withLock {
                tokenFile.writeText(clean)
                userFile.writeText(result.userName)
                state.value = ListenBrainzAccount(result.userName)
            }
        }
        result
    }

    private fun validate(clean: String): ConnectResult {
        if (clean.isEmpty()) return ConnectResult.InvalidToken
        return try {
            val (code, body) = request("GET", "$API_URL/validate-token", clean, null)
            val json = runCatching { JSONObject(body) }.getOrNull()
            when {
                code == 200 && json?.optBoolean("valid") == true -> ConnectResult.Connected(json.optString("user_name"))
                code == 200 || code == 401 -> ConnectResult.InvalidToken
                else -> ConnectResult.NoConnection
            }
        } catch (_: IOException) {
            ConnectResult.NoConnection
        }
    }

    override fun disconnect() {
        state.value = null
        runCatching { dir.listFiles()?.forEach { it.delete() } }
    }

    override suspend fun scrobble(artist: String?, title: String, album: String?, timestampMs: Long) {
        if (state.value == null) return
        val listen = toListen(artist, title, album, timestampMs) ?: return
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val queue = enqueue(loadPending(), listen)
                flush(queue)
            }
        }
    }

    private val similarCache = java.util.concurrent.ConcurrentHashMap<String, List<SimilarArtist>>()

    override suspend fun similarArtists(artistMbid: String): List<SimilarArtist> = withContext(Dispatchers.IO) {
        similarCache[artistMbid]?.let { return@withContext it }
        try {
            val url = "$SIMILAR_URL?artist_mbids=${java.net.URLEncoder.encode(artistMbid, "UTF-8")}&algorithm=$SIMILAR_ALGORITHM"
            val (code, body) = request("GET", url, null, null)
            if (code != 200) return@withContext emptyList()
            parseSimilarArtists(body).also { similarCache[artistMbid] = it }
        } catch (_: IOException) {
            emptyList()
        }
    }

    private fun loadPending(): List<Listen> =
        runCatching { readPending(pendingFile.readText()) }.getOrDefault(emptyList())

    private fun savePending(listens: List<Listen>) {
        runCatching {
            if (listens.isEmpty()) pendingFile.delete() else pendingFile.writeText(writePending(listens))
        }
    }

    /** Manda a fila em lotes. O que não saiu (sem internet, limite de uso, erro do servidor) fica para a próxima. */
    private fun flush(queue: List<Listen>) {
        var rest = queue
        val token = runCatching { tokenFile.readText().trim() }.getOrNull()
        if (token.isNullOrEmpty()) {
            savePending(rest)
            return
        }
        try {
            while (rest.isNotEmpty()) {
                val batch = rest.take(BATCH_SIZE)
                val (code, _) = request("POST", "$API_URL/submit-listens", token, buildPayload(batch, appVersion))
                when {
                    code == 200 -> rest = rest.drop(batch.size)
                    // Token recusado: a conta foi removida ou o token trocado. Desliga, como se a pessoa tivesse saído.
                    code == 401 -> {
                        disconnect()
                        return
                    }
                    // Lote que o servidor não aceita: descartar, senão trava a fila para sempre.
                    code in 400..499 && code != 429 -> rest = rest.drop(batch.size)
                    else -> break
                }
            }
        } catch (_: IOException) {
            // Sem internet (ou modo offline): fica na fila.
        }
        savePending(rest)
    }

    @Throws(IOException::class)
    private fun request(method: String, url: String, token: String?, body: String?): Pair<Int, String> {
        OfflineMode.requireOnline()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            if (token != null) setRequestProperty("Authorization", "Token $token")
            setRequestProperty("User-Agent", USER_AGENT)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return code to text
        } finally {
            connection.disconnect()
        }
    }
}
