// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import java.security.SecureRandom

/** Letras e números sem U (Crockford): 32 símbolos, 6 posições ≈ 30 bits. */
private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
const val ROOM_CODE_LENGTH = 6

/** Código novo de sala, já no formato de tela: "K7M-2QX". */
fun generateRoomCode(random: java.util.Random = SecureRandom()): String =
    formatRoomCode(String(CharArray(ROOM_CODE_LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] }))

/** "k7m2qx" → "K7M-2QX" (só formata; não valida). */
fun formatRoomCode(code: String): String = code.take(3) + "-" + code.drop(3)

/**
 * Lê o que a pessoa digitou ou colou: ignora espaços, hífens e maiúsculas, e
 * trata O por 0 e I ou L por 1 (como a pessoa lê no papel). Devolve os 6
 * símbolos sem hífen, ou `null` se não forem exatamente 6 válidos.
 */
fun normalizeRoomCode(input: String): String? {
    val cleaned = input.uppercase().filter { it.isLetterOrDigit() }.map {
        when (it) {
            'O' -> '0'
            'I', 'L' -> '1'
            else -> it
        }
    }.joinToString("")
    return cleaned.takeIf { it.length == ROOM_CODE_LENGTH && it.all { c -> c in ALPHABET } }
}
