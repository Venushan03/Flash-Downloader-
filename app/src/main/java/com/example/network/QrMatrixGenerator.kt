package com.example.network

/**
 * Pure-Kotlin QR Code Generator (Version 3, Byte mode, Error Correction L: 29x29 modules)
 * for local Wi-Fi URLs up to 53 bytes (e.g. "http://192.168.100.123:8787") with zero external QR deps.
 */
object QrMatrixGenerator {
    private const val SIZE = 29 // Version 3 = 29x29

    // Version 3-L: 55 data codewords, 15 EC codewords
    private const val DATA_CODEWORDS = 55
    private const val EC_CODEWORDS = 15

    fun generate(text: String): Array<BooleanArray> {
        val matrix = Array(SIZE) { BooleanArray(SIZE) }
        val reserved = Array(SIZE) { BooleanArray(SIZE) }

        placeFinder(matrix, reserved, 0, 0)
        placeFinder(matrix, reserved, SIZE - 7, 0)
        placeFinder(matrix, reserved, 0, SIZE - 7)
        placeAlignment(matrix, reserved, 22, 22)
        placeTiming(matrix, reserved)

        // Dark module at (4*3+9, 8) = (21, 8) -> row=21, col=8
        matrix[SIZE - 8][8] = true
        reserved[SIZE - 8][8] = true

        // Reserve format info strips
        for (i in 0..8) {
            if (i != 6) {
                reserved[8][i] = true
                reserved[i][8] = true
            }
        }
        for (i in SIZE - 8 until SIZE) {
            reserved[8][i] = true
            reserved[i][8] = true
        }

        val dataBytes = encodeDataByteMode(text.toByteArray(Charsets.UTF_8).take(53).toByteArray())
        val ecBytes = rsEncode(dataBytes, EC_CODEWORDS)
        val allBits = toBits(dataBytes + ecBytes)

        placeDataBits(matrix, reserved, allBits)
        // Use Mask 0 ((row + col) % 2 == 0)
        applyMask0(matrix, reserved)
        placeFormatInfoMask0(matrix)
        return matrix
    }

    private fun placeFinder(m: Array<BooleanArray>, r: Array<BooleanArray>, top: Int, left: Int) {
        for (dr in -1..7) {
            for (dc in -1..7) {
                val rr = top + dr
                val cc = left + dc
                if (rr !in 0 until SIZE || cc !in 0 until SIZE) continue
                r[rr][cc] = true
                val inBorder = dr in 0..6 && dc in 0..6
                val dark = inBorder && (
                    dr == 0 || dr == 6 || dc == 0 || dc == 6 ||
                        (dr in 2..4 && dc in 2..4)
                    )
                m[rr][cc] = dark
            }
        }
    }

    private fun placeAlignment(m: Array<BooleanArray>, r: Array<BooleanArray>, centerR: Int, centerC: Int) {
        for (dr in -2..2) {
            for (dc in -2..2) {
                val rr = centerR + dr
                val cc = centerC + dc
                r[rr][cc] = true
                m[rr][cc] = (kotlin.math.abs(dr) == 2 || kotlin.math.abs(dc) == 2 || (dr == 0 && dc == 0))
            }
        }
    }

    private fun placeTiming(m: Array<BooleanArray>, r: Array<BooleanArray>) {
        for (i in 8 until SIZE - 8) {
            val dark = (i % 2 == 0)
            m[6][i] = dark; r[6][i] = true
            m[i][6] = dark; r[i][6] = true
        }
    }

    private fun encodeDataByteMode(bytes: ByteArray): ByteArray {
        val bits = ArrayList<Int>(DATA_CODEWORDS * 8)
        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add((value ushr i) and 1)
        }
        pushBits(0b0100, 4) // Byte mode
        pushBits(bytes.size, 8)
        for (b in bytes) pushBits(b.toInt() and 0xFF, 8)
        // Terminator
        val remaining = DATA_CODEWORDS * 8 - bits.size
        pushBits(0, minOf(4, remaining))
        while (bits.size % 8 != 0) bits.add(0)

        val out = ByteArray(DATA_CODEWORDS)
        var idx = 0
        while (idx < bits.size / 8) {
            var v = 0
            for (b in 0..7) v = (v shl 1) or bits[idx * 8 + b]
            out[idx] = v.toByte()
            idx++
        }
        val pad = byteArrayOf(0xEC.toByte(), 0x11)
        var p = 0
        while (idx < DATA_CODEWORDS) {
            out[idx++] = pad[p % 2]
            p++
        }
        return out
    }

    private fun rsEncode(data: ByteArray, ecCount: Int): ByteArray {
        val gfExp = IntArray(512)
        val gfLog = IntArray(256)
        var x = 1
        for (i in 0 until 255) {
            gfExp[i] = x
            gfLog[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) gfExp[i] = gfExp[i - 255]

        fun gfMul(a: Int, b: Int): Int =
            if (a == 0 || b == 0) 0 else gfExp[gfLog[a] + gfLog[b]]

        var gen = intArrayOf(1)
        for (i in 0 until ecCount) {
            val next = IntArray(gen.size + 1)
            val root = gfExp[i]
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor gfMul(gen[j], root)
            }
            gen = next
        }

        val work = IntArray(data.size + ecCount)
        for (i in data.indices) work[i] = data[i].toInt() and 0xFF
        for (i in data.indices) {
            val coef = work[i]
            if (coef != 0) {
                for (j in 1 until gen.size) {
                    work[i + j] = work[i + j] xor gfMul(gen[j], coef)
                }
            }
        }
        return ByteArray(ecCount) { i -> work[data.size + i].toByte() }
    }

    private fun toBits(bytes: ByteArray): IntArray {
        val bits = IntArray(bytes.size * 8)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            for (b in 0..7) bits[i * 8 + b] = (v ushr (7 - b)) and 1
        }
        return bits
    }

    private fun placeDataBits(m: Array<BooleanArray>, r: Array<BooleanArray>, bits: IntArray) {
        var bitIdx = 0
        var up = true
        var col = SIZE - 1
        while (col > 0) {
            if (col == 6) col--
            for (step in 0 until SIZE) {
                val row = if (up) SIZE - 1 - step else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (!r[row][c]) {
                        m[row][c] = if (bitIdx < bits.size) bits[bitIdx++] == 1 else false
                    }
                }
            }
            up = !up
            col -= 2
        }
    }

    private fun applyMask0(m: Array<BooleanArray>, r: Array<BooleanArray>) {
        for (row in 0 until SIZE) {
            for (col in 0 until SIZE) {
                if (!r[row][col] && (row + col) % 2 == 0) {
                    m[row][col] = !m[row][col]
                }
            }
        }
    }

    private fun placeFormatInfoMask0(m: Array<BooleanArray>) {
        // EC Level L (01) + Mask 0 (000) -> BCH + mask 101010000010010 = 0x77C4 (15 bits MSB->LSB)
        val formatBits = 0b111011111000100
        for (i in 0..5) m[8][i] = ((formatBits ushr (14 - i)) and 1) == 1
        m[8][7] = ((formatBits ushr 8) and 1) == 1
        m[8][8] = ((formatBits ushr 7) and 1) == 1
        m[7][8] = ((formatBits ushr 6) and 1) == 1
        for (i in 0..5) m[5 - i][8] = ((formatBits ushr (5 - i)) and 1) == 1

        for (i in 0..7) m[SIZE - 1 - i][8] = ((formatBits ushr (14 - i)) and 1) == 1
        for (i in 8..14) m[8][SIZE - 15 + i] = ((formatBits ushr (14 - i)) and 1) == 1
    }
}
