// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.feature.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueGenerationTest {
    @Test
    fun acrescentarNoFimNaoRefazOCarrossel() {
        val g = QueueGeneration()
        val first = g.keyFor(listOf("a", "b"))
        assertEquals(first, g.keyFor(listOf("a", "b", "c")))
        assertEquals(first, g.keyFor(listOf("a", "b", "c", "d")))
        assertEquals(first, g.keyFor(listOf("a", "b", "c", "d"))) // recomposição sem mudança
    }

    @Test
    fun mudarAOrdemRemoverOuTrocarRefazOCarrossel() {
        val g = QueueGeneration()
        val first = g.keyFor(listOf("a", "b", "c"))
        val moved = g.keyFor(listOf("a", "c", "b"))
        assertNotEquals(first, moved)
        val removed = g.keyFor(listOf("a", "c"))
        assertNotEquals(moved, removed)
        assertNotEquals(removed, g.keyFor(listOf("x", "y", "z"))) // fila trocada (mix, aleatório)
    }

    @Test
    fun puloDeFilaNovaDepoisDeAcrescentarContinuaFuncionando() {
        assertTrue(queueOnlyGrew(listOf("a"), listOf("a", "b")))
        assertFalse(queueOnlyGrew(listOf("a", "b"), listOf("b", "a", "c")))
        assertFalse(queueOnlyGrew(emptyList(), listOf("a")))
        assertFalse(queueOnlyGrew(listOf("a", "b"), listOf("a")))
    }
}
