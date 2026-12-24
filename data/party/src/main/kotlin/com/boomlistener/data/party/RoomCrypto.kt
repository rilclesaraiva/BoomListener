// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * Mesmo formato do laboratório (docs/party-lab), para o app e a página se
 * entenderem: chave = PBKDF2-SHA256(código, sal fixo, 100 mil voltas) → AES-GCM
 * de 256 bits; mensagem = base64url(iv de 12 bytes + texto cifrado com a marca
 * de 16 bytes). Só o aperto de mão passa por aqui, nunca a música.
 * Limite conhecido: o código tem ~30 bits, então quem opera o broker pode
 * adivinhá-lo offline; o PAKE continua previsto (o que vazaria é o SDP, com
 * endereços que o STUN já mostra).
 */
private const val SALT = "boomlistener-party-v1"
private const val ITERATIONS = 100_000
private const val TOPIC_PREFIX = "boomlistener/party/v1/"

/** Chave da sala a partir dos 6 símbolos já normalizados (sem hífen). */
fun deriveRoomKey(code: String, iterations: Int = ITERATIONS): SecretKey {
    val spec = PBEKeySpec(code.toCharArray(), SALT.toByteArray(Charsets.UTF_8), iterations, 256)
    val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    return SecretKeySpec(bytes, "AES")
}

/** Tópico MQTT da sala: o hash do código, nunca o código. */
fun roomTopic(code: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest("room:$code".toByteArray(Charsets.UTF_8))
    return TOPIC_PREFIX + digest.joinToString("") { "%02x".format(it) }.take(32)
}

fun sealMessage(key: SecretKey, plain: String, random: SecureRandom = SecureRandom()): String {
    val iv = ByteArray(12).also { random.nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
    val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    return Base64.getUrlEncoder().encodeToString(iv + sealed)
}

/** `null` para mensagem de outra sala, adulterada ou quebrada. */
fun openMessage(key: SecretKey, text: String): String? = runCatching {
    val raw = Base64.getUrlDecoder().decode(text.trim())
    if (raw.size < 12 + 16) return null
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw.copyOfRange(0, 12)))
    String(cipher.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
}.getOrNull()

/** O que anfitrião e convidado trocam no ponto de encontro. */
data class SignalMessage(
    /** "host" ou "guest". */
    val from: String,
    /** Id único da mensagem (para descartar cópias vindas de outro broker). */
    val id: String,
    /** "join", "offer" ou "answer". */
    val type: String,
    /** Id do convidado a quem a mensagem se refere. */
    val guest: String,
    val sdp: String? = null,
)

fun SignalMessage.toJson(): String = JSONObject().put("from", from).put("i", id).put("t", type).put("g", guest)
    .apply { if (sdp != null) put("sdp", sdp) }.toString()

fun parseSignalMessage(text: String): SignalMessage? = runCatching {
    val o = JSONObject(text)
    SignalMessage(o.getString("from"), o.getString("i"), o.getString("t"), o.getString("g"), if (o.has("sdp")) o.getString("sdp") else null)
}.getOrNull()

/** Filtro de chegada: ignora o eco das próprias mensagens e as cópias já vistas. */
class SignalFilter(private val myRole: String, private val maxRemembered: Int = 512) {
    private val seen = LinkedHashSet<String>()

    fun accept(message: SignalMessage): Boolean {
        if (message.from == myRole) return false
        if (!seen.add(message.id)) return false
        if (seen.size > maxRemembered) seen.remove(seen.first())
        return true
    }
}
