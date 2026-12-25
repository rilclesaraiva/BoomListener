// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeTest {
    private fun rows(text: String) = QrCode.encode(text)!!.map { row -> row.joinToString("") { if (it) "#" else "." } }

    /** Matrizes geradas por um protótipo em Python, que dois leitores independentes (OpenCV e zxing-cpp) decodificaram de volta ao texto. */
    @Test
    fun linkDaSalaGeraAMatrizEsperada() {
        assertEquals(GOLDEN_LINK, rows("https://rilclesaraiva.github.io/BoomListener/party/#K7M2QX"))
    }

    @Test
    fun textoCurtoCabeNaVersaoUm() {
        assertEquals(GOLDEN_A, rows("A"))
    }

    @Test
    fun tamanhoCresceComOTextoEOLimiteDevolveNulo() {
        assertEquals(21, QrCode.encode("a")!!.size)
        assertEquals(25, QrCode.encode("a".repeat(15))!!.size) // versão 2
        assertEquals(33, QrCode.encode("a".repeat(62))!!.size) // versão 4
        assertEquals(41, QrCode.encode("a".repeat(QrCode.MAX_BYTES))!!.size) // versão 6
        assertNull(QrCode.encode("a".repeat(QrCode.MAX_BYTES + 1)))
    }

    @Test
    fun contaBytesEmUtf8() {
        assertNotNull(QrCode.encode("é".repeat(53))) // 106 bytes
        assertNull(QrCode.encode("é".repeat(54)))
    }

    @Test
    fun osTresCantosTemOQuadradoDeLocalizacao() {
        val m = QrCode.encode("https://x.y/#ABCDEF")!!
        val n = m.size
        for ((r0, c0) in listOf(0 to 0, 0 to n - 7, n - 7 to 0)) {
            assertTrue(m[r0][c0] && m[r0][c0 + 6] && m[r0 + 6][c0] && m[r0 + 6][c0 + 6])
            assertTrue(!m[r0 + 1][c0 + 1] && m[r0 + 2][c0 + 2] && m[r0 + 3][c0 + 3])
        }
    }

    private companion object {
        val GOLDEN_LINK = listOf(
            "#######...#..#..####...#..#######",
            "#.....#....#.###.##.#.#.#.#.....#",
            "#.###.#.###.##..#....##...#.###.#",
            "#.###.#.#...#.#.###...###.#.###.#",
            "#.###.#.######.#.#..#####.#.###.#",
            "#.....#.#......###..###.#.#.....#",
            "#######.#.#.#.#.#.#.#.#.#.#######",
            "........#.#...##..##.####........",
            "#.#####..#...###.#....#.#.#####..",
            ".##..#..#####.....######..##.##.#",
            "..######.####..#.#...#......#.##.",
            ".#.##..#.#..#.#....###.####.###.#",
            "#...#.##..#....#......#..#..##...",
            "#.####.#.#....###.##.#.#.##..#.##",
            "#.#####.#######..#..#....##..#.#.",
            "##..##..#.##.##.#..####..######..",
            "#####.###.#.##...#.##.#.##.##...#",
            "###.#..#.#...##.######.#.###.##..",
            "....###.##..#####...##..##.##.##.",
            "#..###....###.###....##....######",
            ".#.#.#####..##.#.###..####.###.##",
            "##.###....#.#.##.#.#.###..#..#..#",
            "#..##.#.##.....#..#.##..#..#.#.#.",
            "#...#...#.###.##.....###..#.###.#",
            "#.##..##..#.#...##.#..#######...#",
            "........####.##.#..####.#...#.#.#",
            "#######....##.##.##.#..##.#.#.#..",
            "#.....#.#...#.##..#..#.##...#####",
            "#.###.#.#.....#.#...#.#.######.##",
            "#.###.#.##..#####..#######..##.##",
            "#.###.#.#.####.##.........##.##..",
            "#.....#.....#.##..#.##...#..###..",
            "#######.######.#.#....####.#..##.",
        )
        val GOLDEN_A = listOf(
            "#######.#..#..#######",
            "#.....#.#####.#.....#",
            "#.###.#...#.#.#.###.#",
            "#.###.#.##.##.#.###.#",
            "#.###.#..###..#.###.#",
            "#.....#..#.##.#.....#",
            "#######.#.#.#.#######",
            "........##.##........",
            "#.##.###..###.#..#.##",
            ".#.##..#.#.####..#...",
            "##..###.##.#.....##.#",
            "#.##.#.....#..#####..",
            "#..####..#..#..#..#..",
            "........#.##..#..#..#",
            "#######.#..##..#.#...",
            "#.....#.##.....##.##.",
            "#.###.#..##.#####...#",
            "#.###.#.####..######.",
            "#.###.#.#.#.#.##.....",
            "#.....#...#..#.#..#.#",
            "#######.#....#..#....",
        )
    }
}
