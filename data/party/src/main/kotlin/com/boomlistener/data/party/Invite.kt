// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Convite compacto: JSON → deflate cru → base64url, com "z" na frente (o "r" é
 * sem compressão). É o mesmo formato do laboratório (`docs/party-lab`), então
 * os dois se entendem. Serve para o convite e para a resposta.
 */
fun packInvite(sdp: String): String {
    val json = JSONObject().put("sdp", sdp).toString().toByteArray(Charsets.UTF_8)
    val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
    deflater.setInput(json)
    deflater.finish()
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(1024)
    while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
    deflater.end()
    return "z" + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
}

private val FRAGMENT = Regex("[#&]o=([A-Za-z0-9_-]+)")

/**
 * Lê um convite colado inteiro, como link ("…#o=…") ou só o código. Devolve o
 * SDP, ou `null` se estiver incompleto, corrompido ou grande demais.
 */
fun unpackInvite(text: String, maxBytes: Int = 64 * 1024): String? = runCatching {
    val raw = (FRAGMENT.find(text)?.groupValues?.get(1) ?: text).filter { !it.isWhitespace() }
    if (raw.length < 2) return null
    val bytes = Base64.getUrlDecoder().decode(raw.drop(1))
    val json = when (raw[0]) {
        'z' -> {
            val inflater = Inflater(true)
            inflater.setInput(bytes)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(buffer, 0, n)
                if (out.size() > maxBytes) return null // bomba de compressão
            }
            inflater.end()
            out.toByteArray()
        }
        'r' -> bytes
        else -> return null
    }
    JSONObject(String(json, Charsets.UTF_8)).getString("sdp").takeIf { it.isNotBlank() }
}.getOrNull()
