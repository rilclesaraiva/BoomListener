// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.common

/**
 * Gerador mínimo de QR Code (ISO/IEC 18004) para o convite da sala: modo de
 * bytes, correção de erros nível M, versões 1 a 6 (até [MAX_BYTES] bytes). Só
 * desenha um código na tela; o app não lê QR nem usa a câmera.
 *
 * Escolhas: versões pequenas bastam para um link curto e mantêm os módulos
 * grandes para a câmera de outro celular; a máscara é a de menor penalidade
 * pelas quatro regras da norma.
 */
object QrCode {
    /** Maior texto (em bytes UTF-8) que cabe na maior versão suportada. */
    const val MAX_BYTES = 106

    // Por versão (1..6): palavras-código no total, de correção por bloco, número de blocos.
    private val TOTAL_CODEWORDS = intArrayOf(26, 44, 70, 100, 134, 172)
    private val EC_PER_BLOCK = intArrayOf(10, 16, 26, 18, 24, 16)
    private val BLOCKS = intArrayOf(1, 1, 1, 2, 2, 4)
    private val ALIGNMENT = arrayOf(
        intArrayOf(), intArrayOf(6, 18), intArrayOf(6, 22), intArrayOf(6, 26), intArrayOf(6, 30), intArrayOf(6, 34),
    )

    private val EXP = IntArray(512)
    private val LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            EXP[i] = x
            LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) EXP[i] = EXP[i - 255]
    }

    /** A matriz de módulos (`true` = escuro), sem a borda branca, ou `null` se o texto não cabe. */
    fun encode(text: String): Array<BooleanArray>? {
        val data = text.toByteArray(Charsets.UTF_8)
        val version = (1..6).firstOrNull { data.size <= dataCodewords(it) - 2 } ?: return null
        val codewords = interleave(version, dataCodewordsOf(version, data))
        var best: Array<BooleanArray>? = null
        var bestPenalty = Int.MAX_VALUE
        for (mask in 0 until 8) {
            val matrix = build(version, codewords, mask)
            val penalty = penalty(matrix)
            if (penalty < bestPenalty) { bestPenalty = penalty; best = matrix }
        }
        return best
    }

    private fun dataCodewords(version: Int) = TOTAL_CODEWORDS[version - 1] - EC_PER_BLOCK[version - 1] * BLOCKS[version - 1]

    private fun dataCodewordsOf(version: Int, data: ByteArray): IntArray {
        val capacityBits = dataCodewords(version) * 8
        val bits = ArrayList<Int>(capacityBits)
        fun put(value: Int, count: Int) { for (i in count - 1 downTo 0) bits += (value shr i) and 1 }
        put(4, 4) // modo de bytes
        put(data.size, 8)
        for (b in data) put(b.toInt() and 0xFF, 8)
        put(0, minOf(4, capacityBits - bits.size))
        while (bits.size % 8 != 0) bits += 0
        var pad = 0
        while (bits.size < capacityBits) { put(if (pad % 2 == 0) 0xEC else 0x11, 8); pad++ }
        return IntArray(bits.size / 8) { i -> (0 until 8).fold(0) { acc, j -> (acc shl 1) or bits[i * 8 + j] } }
    }

    private fun interleave(version: Int, data: IntArray): IntArray {
        val blocks = BLOCKS[version - 1]
        val ecLen = EC_PER_BLOCK[version - 1]
        val per = data.size / blocks
        val dataBlocks = List(blocks) { data.copyOfRange(it * per, (it + 1) * per) }
        val ecBlocks = dataBlocks.map { remainder(it, ecLen) }
        val out = ArrayList<Int>(TOTAL_CODEWORDS[version - 1])
        for (i in 0 until per) for (b in dataBlocks) out += b[i]
        for (i in 0 until ecLen) for (e in ecBlocks) out += e[i]
        return out.toIntArray()
    }

    private fun multiply(a: Int, b: Int) = if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]

    private fun generator(degree: Int): IntArray {
        var g = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(g.size + 1)
            for (j in g.indices) {
                next[j] = next[j] xor g[j]
                next[j + 1] = next[j + 1] xor multiply(g[j], EXP[i])
            }
            g = next
        }
        return g
    }

    private fun remainder(data: IntArray, degree: Int): IntArray {
        val g = generator(degree)
        var result = IntArray(degree)
        for (b in data) {
            val factor = b xor result[0]
            result = result.copyOfRange(1, degree) + 0
            for (i in 0 until degree) result[i] = result[i] xor multiply(g[i + 1], factor)
        }
        return result
    }

    private fun formatBits(mask: Int): Int {
        var rem = mask // nível M = 00
        repeat(10) { rem = (rem shl 1) xor ((rem shr 9) * 0x537) }
        return ((mask shl 10) or rem) xor 0x5412
    }

    private fun maskApplies(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> (r / 2 + c / 3) % 2 == 0
        5 -> (r * c) % 2 + (r * c) % 3 == 0
        6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
        else -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
    }

    private fun build(version: Int, codewords: IntArray, mask: Int): Array<BooleanArray> {
        val n = 17 + 4 * version
        val m = Array(n) { BooleanArray(n) }
        val fixed = Array(n) { BooleanArray(n) }
        fun set(r: Int, c: Int, value: Boolean) { m[r][c] = value; fixed[r][c] = true }
        for (i in 0 until n) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        fun finder(cr: Int, cc: Int) {
            for (dr in -4..4) for (dc in -4..4) {
                val r = cr + dr
                val c = cc + dc
                if (r in 0 until n && c in 0 until n) {
                    val d = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                    set(r, c, d != 2 && d != 4)
                }
            }
        }
        finder(3, 3); finder(3, n - 4); finder(n - 4, 3)
        val pos = ALIGNMENT[version - 1]
        for (i in pos.indices) for (j in pos.indices) {
            if ((i == 0 && j == 0) || (i == 0 && j == pos.size - 1) || (i == pos.size - 1 && j == 0)) continue
            for (dr in -2..2) for (dc in -2..2) set(pos[i] + dr, pos[j] + dc, maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1)
        }
        val f = formatBits(mask)
        fun bit(i: Int) = (f shr i) and 1 == 1
        for (i in 0..5) set(i, 8, bit(i))
        set(7, 8, bit(6)); set(8, 8, bit(7)); set(8, 7, bit(8))
        for (i in 9..14) set(8, 14 - i, bit(i))
        for (i in 0..7) set(8, n - 1 - i, bit(i))
        for (i in 8..14) set(n - 15 + i, 8, bit(i))
        set(n - 8, 8, true) // módulo escuro
        val remainderBits = if (version == 1) 0 else 7
        val stream = BooleanArray(codewords.size * 8 + remainderBits)
        for (i in codewords.indices) for (j in 0 until 8) stream[i * 8 + j] = (codewords[i] shr (7 - j)) and 1 == 1
        var k = 0
        var right = n - 1
        var up = true
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until n) for (j in 0..1) {
                val c = right - j
                val r = if (up) n - 1 - vert else vert
                if (!fixed[r][c] && k < stream.size) { m[r][c] = stream[k]; k++ }
            }
            up = !up
            right -= 2
        }
        for (r in 0 until n) for (c in 0 until n) if (!fixed[r][c] && maskApplies(mask, r, c)) m[r][c] = !m[r][c]
        return m
    }

    private fun penalty(m: Array<BooleanArray>): Int {
        val n = m.size
        var p = 0
        val lines = ArrayList<BooleanArray>(2 * n)
        for (r in 0 until n) lines += m[r]
        for (c in 0 until n) lines += BooleanArray(n) { m[it][c] }
        val finderLike = arrayOf(
            booleanArrayOf(true, false, true, true, true, false, true, false, false, false, false),
            booleanArrayOf(false, false, false, false, true, false, true, true, true, false, true),
        )
        for (line in lines) {
            var run = 1
            for (i in 1 until n) {
                if (line[i] == line[i - 1]) run++ else { if (run >= 5) p += run - 2; run = 1 }
            }
            if (run >= 5) p += run - 2
            for (pattern in finderLike) for (i in 0..n - 11) {
                if (pattern.indices.all { line[i + it] == pattern[it] }) p += 40
            }
        }
        for (r in 0 until n - 1) for (c in 0 until n - 1) {
            if (m[r][c] == m[r][c + 1] && m[r][c] == m[r + 1][c] && m[r][c] == m[r + 1][c + 1]) p += 3
        }
        val dark = m.sumOf { row -> row.count { it } }
        val total = n * n
        val diff = kotlin.math.abs(dark * 20 - total * 10)
        p += ((diff + total - 1) / total - 1) * 10
        return p
    }
}
