// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.data.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class RoomCodeTest {
    @Test
    fun formatoXxxHifenXxx() {
        val code = generateRoomCode(Random(1))
        assertTrue(code, Regex("[0-9A-Z]{3}-[0-9A-Z]{3}").matches(code))
        assertTrue(code.none { it in "ILOU" })
    }

    @Test
    fun codigosDiferentesEmChamadasDiferentes() {
        val seen = (1..200).map { generateRoomCode(Random(it.toLong())) }.toSet()
        assertTrue(seen.size > 190)
        assertNotEquals(generateRoomCode(Random(1)), generateRoomCode(Random(2)))
    }

    @Test
    fun digitadoComoPessoaLe() {
        assertEquals("K7M2QX", normalizeRoomCode("k7m-2qx"))
        assertEquals("K7M2QX", normalizeRoomCode("  K7M 2QX "))
    }

    @Test
    fun letrasConfundiveisViramNumeros() {
        // O → 0; I e L → 1
        assertEquals("011ABC", normalizeRoomCode("OIL-ABC"))
    }

    @Test
    fun invalidosViramNull() {
        assertNull(normalizeRoomCode("K7M-2Q"))
        assertNull(normalizeRoomCode("K7M-2QXX"))
        assertNull(normalizeRoomCode("K7M-2QU")) // U não existe no alfabeto
        assertNull(normalizeRoomCode(""))
    }

    @Test
    fun geradoPassaPeloNormalizador() {
        repeat(50) {
            val code = generateRoomCode(Random(it.toLong()))
            assertEquals(code.replace("-", ""), normalizeRoomCode(code))
        }
    }
}
