// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.wikipedia

import android.content.Context
import com.boomlistener.core.common.DiagnosticLog
import com.boomlistener.core.common.OfflineMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

// A Wikimedia pede um User-Agent que identifique o app e dê um contato.
private const val USER_AGENT = "BoomListener ( https://github.com/rilclesaraiva/BoomListener )"

// Biografias mudam pouco: ficam guardadas por uma semana.
private const val CACHE_TTL_MS = 7L * 24 * 60 * 60 * 1000

internal class HttpWikipediaRepository(context: Context) : WikipediaRepository {

    private val cacheDir = File(context.cacheDir, "wikipedia").apply { mkdirs() }

    override suspend fun artistBio(wikidataId: String, language: String): BioResult = withContext(Dispatchers.IO) {
        if (!WIKIDATA_ID.matches(wikidataId)) return@withContext BioResult.NotFound
        try {
            val languages = languagesToTry(language)
            val sites = languages.joinToString("|") { "${it}wiki" }
            val entity = getJson(
                "https://www.wikidata.org/w/api.php?action=wbgetentities&ids=$wikidataId&props=sitelinks" +
                    "&sitefilter=${encode(sites)}&format=json",
            )
            val links = entity.optJSONObject("entities")?.optJSONObject(wikidataId)?.optJSONObject("sitelinks")
            val titles = languages.mapNotNull { lang ->
                links?.optJSONObject("${lang}wiki")?.optString("title")?.takeIf { it.isNotBlank() }?.let { lang to it }
            }.toMap()
            DiagnosticLog.log("bio", "Wikidata: artigos em ${titles.keys.sorted()}")
            val (lang, title) = pickSitelink(titles, language) ?: return@withContext BioResult.NotFound

            val page = getJson(
                "https://$lang.wikipedia.org/w/api.php?action=query&prop=extracts%7Cinfo&exintro=1&explaintext=1" +
                    "&redirects=1&inprop=url&titles=${encode(title)}&format=json&formatversion=2",
            )
            val pageJson = page.optJSONObject("query")?.optJSONArray("pages")?.optJSONObject(0)
                ?: return@withContext BioResult.NotFound
            if (pageJson.optBoolean("missing")) return@withContext BioResult.NotFound
            val (summary, content) = splitIntro(pageJson.optString("extract"))
                ?: return@withContext BioResult.NotFound
            val url = pageJson.optString("fullurl").ifBlank { "https://$lang.wikipedia.org/wiki/${encode(title.replace(' ', '_'))}" }
            BioResult.Found(ArtistBio(summary, content, url, lang))
        } catch (e: Exception) {
            DiagnosticLog.log("bio", "Wikimedia: erro ${e.javaClass.simpleName}: ${e.message}")
            BioResult.Failed
        }
    }

    /** GET com cache em arquivo. Erro vira exceção (e não vai para o cache). */
    private fun getJson(url: String): JSONObject {
        val file = File(cacheDir, sha1(url) + ".json")
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < CACHE_TTL_MS) {
            runCatching { return JSONObject(file.readText()) }
        }
        OfflineMode.requireOnline()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) { "Wikimedia ${connection.responseCode}" }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            if (json.has("error")) error("Wikimedia respondeu erro")
            runCatching { file.writeText(body) }
            return json
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

private val WIKIDATA_ID = Regex("Q\\d+")
