// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

/** Página do projeto que recebe o link (o código vai depois do `#`, que nunca sai do aparelho de quem abre). */
const val INVITE_PAGE = "https://rilclesaraiva.github.io/BoomListener/party/"

private val PAGE_LINK = Regex("^https://rilclesaraiva\\.github\\.io/BoomListener/party/?#([^#?\\s]+)$", RegexOption.IGNORE_CASE)
private val APP_LINK = Regex("^boomlistener://party/?\\?code=([^&#\\s]+)$", RegexOption.IGNORE_CASE)

/** O link de convite para um código (com ou sem hífen), ou `null` se o código não vale. */
fun roomInviteLink(code: String): String? = normalizeRoomCode(code)?.let { "$INVITE_PAGE#$it" }

/**
 * O código dentro de um link de convite (o da página do projeto ou o do app,
 * `boomlistener://party?code=…`), ou `null` se não é um convite válido.
 */
fun parseRoomInvite(link: String?): String? {
    val text = link?.trim() ?: return null
    val raw = (PAGE_LINK.find(text) ?: APP_LINK.find(text))?.groupValues?.get(1) ?: return null
    return normalizeRoomCode(raw)
}
