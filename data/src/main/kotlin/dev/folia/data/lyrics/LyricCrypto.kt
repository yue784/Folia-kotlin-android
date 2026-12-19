package dev.folia.data.lyrics

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * 平台歌词加密/压缩的 Kotlin 移植（上游 `packages/folium-source-kit/src/{krcDecrypt,qrcDecrypt}.ts`）。
 *
 * - KRC（酷狗）：跳过 4 字节 `krc1` 魔数，按固定 XOR 密钥轮转解密，再 zlib 解压；
 * - QRC（QQ）：hex → 3DES 解密（上游自带的位级 DES 实现；与 JCE 标准 DES 的密钥用法
 *   并不等价，必须逐行移植才能解出 QQ 的密文）→ zlib 解压。
 *
 * 上游浏览器用 `DecompressionStream('deflate')`（zlib 封装）；这里用 `Inflater()` 默认构造，
 * 若数据其实是裸 deflate（`nowrap=true`）再兜底一次。
 */
object LyricCrypto {

    private val KRC_KEY = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)

    private const val QRC_KEY_TEXT = "!@#)(*$%123ZXC!@!@#)(NHL"

    /** 酷狗 KRC 解密（输入含 `krc1` 头的原始字节，输出 UTF-8 歌词文本）。 */
    fun krcDecrypt(encrypted: ByteArray): String {
        require(encrypted.size > 4) { "Invalid KRC data: too short" }
        val decrypted = ByteArray(encrypted.size - 4)
        for (index in decrypted.indices) {
            val source = encrypted[index + 4].toInt() and 0xFF
            decrypted[index] = (source xor KRC_KEY[index % KRC_KEY.size]).toByte()
        }
        return String(inflate(decrypted), Charsets.UTF_8)
    }

    /** QQ QRC 解密：接受 hex 字符串（允许首尾空白/大小写）或原始字节。 */
    fun qrcDecrypt(hexOrBytes: Any): String {
        val encrypted = when (hexOrBytes) {
            is String -> decodeHex(hexOrBytes)
            is ByteArray -> hexOrBytes
            else -> error("Unsupported QRC input")
        }
        require(encrypted.isNotEmpty()) { "No data to decrypt" }
        val schedule = tripledesKeySetup(QRC_KEY_TEXT.toByteArray(Charsets.UTF_8), 0)
        val decrypted = ByteArray(encrypted.size)
        var offset = 0
        while (offset < encrypted.size) {
            val blockLength = minOf(8, encrypted.size - offset)
            val block = IntArray(8)
            for (index in 0 until blockLength) {
                block[index] = encrypted[offset + index].toInt() and 0xFF
            }
            val decryptedBlock = tripledesCrypt(block, schedule)
            for (index in 0 until blockLength) {
                decrypted[offset + index] = decryptedBlock[index].toByte()
            }
            offset += 8
        }
        return String(inflate(decrypted), Charsets.UTF_8)
    }

    private fun decodeHex(value: String): ByteArray {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return ByteArray(0)
        val pairs = trimmed.chunked(2)
        val out = ByteArray(pairs.size)
        pairs.forEachIndexed { index, pair ->
            require(pair.length == 2) { "Invalid hex length" }
            out[index] = pair.toInt(16).toByte()
        }
        return out
    }

    private fun inflate(bytes: ByteArray): ByteArray {
        runCatching { return inflate(bytes, nowrap = false) }
        return inflate(bytes, nowrap = true)
    }

    private fun inflate(bytes: ByteArray, nowrap: Boolean): ByteArray {
        val inflater = Inflater(nowrap)
        try {
            inflater.setInput(bytes)
            val out = ByteArrayOutputStream(bytes.size * 2 + 64)
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count > 0) {
                    out.write(buffer, 0, count)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    // ---------------------------------------------------------------------
    // 上游自定义 DES/3DES（qrcDecrypt.ts 逐行移植）
    // ---------------------------------------------------------------------

    private val SBOX: Array<IntArray> = arrayOf(
        intArrayOf(
            14, 4, 13, 1, 2, 15, 11, 8, 3, 10, 6, 12, 5, 9, 0, 7,
            0, 15, 7, 4, 14, 2, 13, 1, 10, 6, 12, 11, 9, 5, 3, 8,
            4, 1, 14, 8, 13, 6, 2, 11, 15, 12, 9, 7, 3, 10, 5, 0,
            15, 12, 8, 2, 4, 9, 1, 7, 5, 11, 3, 14, 10, 0, 6, 13,
        ),
        intArrayOf(
            15, 1, 8, 14, 6, 11, 3, 4, 9, 7, 2, 13, 12, 0, 5, 10,
            3, 13, 4, 7, 15, 2, 8, 15, 12, 0, 1, 10, 6, 9, 11, 5,
            0, 14, 7, 11, 10, 4, 13, 1, 5, 8, 12, 6, 9, 3, 2, 15,
            13, 8, 10, 1, 3, 15, 4, 2, 11, 6, 7, 12, 0, 5, 14, 9,
        ),
        intArrayOf(
            10, 0, 9, 14, 6, 3, 15, 5, 1, 13, 12, 7, 11, 4, 2, 8,
            13, 7, 0, 9, 3, 4, 6, 10, 2, 8, 5, 14, 12, 11, 15, 1,
            13, 6, 4, 9, 8, 15, 3, 0, 11, 1, 2, 12, 5, 10, 14, 7,
            1, 10, 13, 0, 6, 9, 8, 7, 4, 15, 14, 3, 11, 5, 2, 12,
        ),
        intArrayOf(
            7, 13, 14, 3, 0, 6, 9, 10, 1, 2, 8, 5, 11, 12, 4, 15,
            13, 8, 11, 5, 6, 15, 0, 3, 4, 7, 2, 12, 1, 10, 14, 9,
            10, 6, 9, 0, 12, 11, 7, 13, 15, 1, 3, 14, 5, 2, 8, 4,
            3, 15, 0, 6, 10, 10, 13, 8, 9, 4, 5, 11, 12, 7, 2, 14,
        ),
        intArrayOf(
            2, 12, 4, 1, 7, 10, 11, 6, 8, 5, 3, 15, 13, 0, 14, 9,
            14, 11, 2, 12, 4, 7, 13, 1, 5, 0, 15, 10, 3, 9, 8, 6,
            4, 2, 1, 11, 10, 13, 7, 8, 15, 9, 12, 5, 6, 3, 0, 14,
            11, 8, 12, 7, 1, 14, 2, 13, 6, 15, 0, 9, 10, 4, 5, 3,
        ),
        intArrayOf(
            12, 1, 10, 15, 9, 2, 6, 8, 0, 13, 3, 4, 14, 7, 5, 11,
            10, 15, 4, 2, 7, 12, 9, 5, 6, 1, 13, 14, 0, 11, 3, 8,
            9, 14, 15, 5, 2, 8, 12, 3, 7, 0, 4, 10, 1, 13, 11, 6,
            4, 3, 2, 12, 9, 5, 15, 10, 11, 14, 1, 7, 6, 0, 8, 13,
        ),
        intArrayOf(
            4, 11, 2, 14, 15, 0, 8, 13, 3, 12, 9, 7, 5, 10, 6, 1,
            13, 0, 11, 7, 4, 9, 1, 10, 14, 3, 5, 12, 2, 15, 8, 6,
            1, 4, 11, 13, 12, 3, 7, 14, 10, 15, 6, 8, 0, 5, 9, 2,
            6, 11, 13, 8, 1, 4, 10, 7, 9, 5, 0, 15, 14, 2, 3, 12,
        ),
        intArrayOf(
            13, 2, 8, 4, 6, 15, 11, 1, 10, 9, 3, 14, 5, 0, 12, 7,
            1, 15, 13, 8, 10, 3, 7, 4, 12, 5, 6, 11, 0, 14, 9, 2,
            7, 11, 4, 1, 9, 12, 14, 2, 0, 6, 10, 13, 15, 3, 5, 8,
            2, 1, 14, 7, 4, 10, 8, 13, 15, 12, 9, 0, 3, 5, 6, 11,
        ),
    )

    private fun bitnum(a: IntArray, b: Int, c: Int): Int {
        val index = (b / 32) * 4 + 3 - (b % 32) / 8
        val shift = 7 - b % 8
        return ((a[index] ushr shift) and 1) shl c
    }

    private fun bitnumIntr(a: Int, b: Int, c: Int): Int = (((a ushr (31 - b)) and 1) shl c)

    private fun bitnumIntl(a: Int, b: Int, c: Int): Int = (((a shl b) and Int.MIN_VALUE) ushr c)

    private fun sboxBit(a: Int): Int = (a and 32) or ((a and 31) shr 1) or ((a and 1) shl 4)

    private fun initialPermutation(input: IntArray): Pair<Int, Int> {
        val s0 = (
            bitnum(input, 57, 31) or bitnum(input, 49, 30) or bitnum(input, 41, 29) or bitnum(input, 33, 28) or
                bitnum(input, 25, 27) or bitnum(input, 17, 26) or bitnum(input, 9, 25) or bitnum(input, 1, 24) or
                bitnum(input, 59, 23) or bitnum(input, 51, 22) or bitnum(input, 43, 21) or bitnum(input, 35, 20) or
                bitnum(input, 27, 19) or bitnum(input, 19, 18) or bitnum(input, 11, 17) or bitnum(input, 3, 16) or
                bitnum(input, 61, 15) or bitnum(input, 53, 14) or bitnum(input, 45, 13) or bitnum(input, 37, 12) or
                bitnum(input, 29, 11) or bitnum(input, 21, 10) or bitnum(input, 13, 9) or bitnum(input, 5, 8) or
                bitnum(input, 63, 7) or bitnum(input, 55, 6) or bitnum(input, 47, 5) or bitnum(input, 39, 4) or
                bitnum(input, 31, 3) or bitnum(input, 23, 2) or bitnum(input, 15, 1) or bitnum(input, 7, 0)
            )
        val s1 = (
            bitnum(input, 56, 31) or bitnum(input, 48, 30) or bitnum(input, 40, 29) or bitnum(input, 32, 28) or
                bitnum(input, 24, 27) or bitnum(input, 16, 26) or bitnum(input, 8, 25) or bitnum(input, 0, 24) or
                bitnum(input, 58, 23) or bitnum(input, 50, 22) or bitnum(input, 42, 21) or bitnum(input, 34, 20) or
                bitnum(input, 26, 19) or bitnum(input, 18, 18) or bitnum(input, 10, 17) or bitnum(input, 2, 16) or
                bitnum(input, 60, 15) or bitnum(input, 52, 14) or bitnum(input, 44, 13) or bitnum(input, 36, 12) or
                bitnum(input, 28, 11) or bitnum(input, 20, 10) or bitnum(input, 12, 9) or bitnum(input, 4, 8) or
                bitnum(input, 62, 7) or bitnum(input, 54, 6) or bitnum(input, 46, 5) or bitnum(input, 38, 4) or
                bitnum(input, 30, 3) or bitnum(input, 22, 2) or bitnum(input, 14, 1) or bitnum(input, 6, 0)
            )
        return s0 to s1
    }

    private fun inversePermutation(s0: Int, s1: Int): IntArray {
        val data = IntArray(8)
        data[3] = bitnumIntr(s1, 7, 7) or bitnumIntr(s0, 7, 6) or bitnumIntr(s1, 15, 5) or
            bitnumIntr(s0, 15, 4) or bitnumIntr(s1, 23, 3) or bitnumIntr(s0, 23, 2) or
            bitnumIntr(s1, 31, 1) or bitnumIntr(s0, 31, 0)
        data[2] = bitnumIntr(s1, 6, 7) or bitnumIntr(s0, 6, 6) or bitnumIntr(s1, 14, 5) or
            bitnumIntr(s0, 14, 4) or bitnumIntr(s1, 22, 3) or bitnumIntr(s0, 22, 2) or
            bitnumIntr(s1, 30, 1) or bitnumIntr(s0, 30, 0)
        data[1] = bitnumIntr(s1, 5, 7) or bitnumIntr(s0, 5, 6) or bitnumIntr(s1, 13, 5) or
            bitnumIntr(s0, 13, 4) or bitnumIntr(s1, 21, 3) or bitnumIntr(s0, 21, 2) or
            bitnumIntr(s1, 29, 1) or bitnumIntr(s0, 29, 0)
        data[0] = bitnumIntr(s1, 4, 7) or bitnumIntr(s0, 4, 6) or bitnumIntr(s1, 12, 5) or
            bitnumIntr(s0, 12, 4) or bitnumIntr(s1, 20, 3) or bitnumIntr(s0, 20, 2) or
            bitnumIntr(s1, 28, 1) or bitnumIntr(s0, 28, 0)
        data[7] = bitnumIntr(s1, 3, 7) or bitnumIntr(s0, 3, 6) or bitnumIntr(s1, 11, 5) or
            bitnumIntr(s0, 11, 4) or bitnumIntr(s1, 19, 3) or bitnumIntr(s0, 19, 2) or
            bitnumIntr(s1, 27, 1) or bitnumIntr(s0, 27, 0)
        data[6] = bitnumIntr(s1, 2, 7) or bitnumIntr(s0, 2, 6) or bitnumIntr(s1, 10, 5) or
            bitnumIntr(s0, 10, 4) or bitnumIntr(s1, 18, 3) or bitnumIntr(s0, 18, 2) or
            bitnumIntr(s1, 26, 1) or bitnumIntr(s0, 26, 0)
        data[5] = bitnumIntr(s1, 1, 7) or bitnumIntr(s0, 1, 6) or bitnumIntr(s1, 9, 5) or
            bitnumIntr(s0, 9, 4) or bitnumIntr(s1, 17, 3) or bitnumIntr(s0, 17, 2) or
            bitnumIntr(s1, 25, 1) or bitnumIntr(s0, 25, 0)
        data[4] = bitnumIntr(s1, 0, 7) or bitnumIntr(s0, 0, 6) or bitnumIntr(s1, 8, 5) or
            bitnumIntr(s0, 8, 4) or bitnumIntr(s1, 16, 3) or bitnumIntr(s0, 16, 2) or
            bitnumIntr(s1, 24, 1) or bitnumIntr(s0, 24, 0)
        return data
    }

    private fun f(state: Int, key: IntArray): Int {
        val t1 = (
            bitnumIntl(state, 31, 0) or
                ((state and 0xf0000000.toInt()) ushr 1) or
                bitnumIntl(state, 4, 5) or
                bitnumIntl(state, 3, 6) or
                ((state and 0x0f000000) ushr 3) or
                bitnumIntl(state, 8, 11) or
                bitnumIntl(state, 7, 12) or
                ((state and 0x00f00000) ushr 5) or
                bitnumIntl(state, 12, 17) or
                bitnumIntl(state, 11, 18) or
                ((state and 0x000f0000) ushr 7) or
                bitnumIntl(state, 16, 23)
            )
        val t2 = (
            bitnumIntl(state, 15, 0) or
                ((state and 0x0000f000) shl 15) or
                bitnumIntl(state, 20, 5) or
                bitnumIntl(state, 19, 6) or
                ((state and 0x00000f00) shl 13) or
                bitnumIntl(state, 24, 11) or
                bitnumIntl(state, 23, 12) or
                ((state and 0x000000f0) shl 11) or
                bitnumIntl(state, 28, 17) or
                bitnumIntl(state, 27, 18) or
                ((state and 0x0000000f) shl 9) or
                bitnumIntl(state, 0, 23)
            )
        val lrgstate = intArrayOf(
            (t1 ushr 24) and 0xff,
            (t1 ushr 16) and 0xff,
            (t1 ushr 8) and 0xff,
            (t2 ushr 24) and 0xff,
            (t2 ushr 16) and 0xff,
            (t2 ushr 8) and 0xff,
        )
        val xorState = IntArray(6) { lrgstate[it] xor key[it] }
        val outputState = (
            (SBOX[0][sboxBit(xorState[0] ushr 2)] shl 28) or
                (SBOX[1][sboxBit(((xorState[0] and 0x03) shl 4) or (xorState[1] ushr 4))] shl 24) or
                (SBOX[2][sboxBit(((xorState[1] and 0x0f) shl 2) or (xorState[2] ushr 6))] shl 20) or
                (SBOX[3][sboxBit(xorState[2] and 0x3f)] shl 16) or
                (SBOX[4][sboxBit(xorState[3] ushr 2)] shl 12) or
                (SBOX[5][sboxBit(((xorState[3] and 0x03) shl 4) or (xorState[4] ushr 4))] shl 8) or
                (SBOX[6][sboxBit(((xorState[4] and 0x0f) shl 2) or (xorState[5] ushr 6))] shl 4) or
                SBOX[7][sboxBit(xorState[5] and 0x3f)]
            )
        return (
            bitnumIntl(outputState, 15, 0) or bitnumIntl(outputState, 6, 1) or bitnumIntl(outputState, 19, 2) or
                bitnumIntl(outputState, 20, 3) or bitnumIntl(outputState, 28, 4) or bitnumIntl(outputState, 11, 5) or
                bitnumIntl(outputState, 27, 6) or bitnumIntl(outputState, 16, 7) or bitnumIntl(outputState, 0, 8) or
                bitnumIntl(outputState, 14, 9) or bitnumIntl(outputState, 22, 10) or bitnumIntl(outputState, 25, 11) or
                bitnumIntl(outputState, 4, 12) or bitnumIntl(outputState, 17, 13) or bitnumIntl(outputState, 30, 14) or
                bitnumIntl(outputState, 9, 15) or bitnumIntl(outputState, 1, 16) or bitnumIntl(outputState, 7, 17) or
                bitnumIntl(outputState, 23, 18) or bitnumIntl(outputState, 13, 19) or bitnumIntl(outputState, 31, 20) or
                bitnumIntl(outputState, 26, 21) or bitnumIntl(outputState, 2, 22) or bitnumIntl(outputState, 8, 23) or
                bitnumIntl(outputState, 18, 24) or bitnumIntl(outputState, 12, 25) or bitnumIntl(outputState, 29, 26) or
                bitnumIntl(outputState, 5, 27) or bitnumIntl(outputState, 21, 28) or bitnumIntl(outputState, 10, 29) or
                bitnumIntl(outputState, 3, 30) or bitnumIntl(outputState, 24, 31)
            )
    }

    private fun crypt(inputData: IntArray, key: Array<IntArray>): IntArray {
        var s0 = initialPermutation(inputData).first
        var s1 = initialPermutation(inputData).second
        for (idx in 0 until 15) {
            val previousS1 = s1
            s1 = f(s1, key[idx]) xor s0
            s0 = previousS1
        }
        s0 = f(s1, key[15]) xor s0
        return inversePermutation(s0, s1)
    }

    private fun keySchedule(key: IntArray, mode: Int): Array<IntArray> {
        val schedule = Array(16) { IntArray(6) }
        val keyRndShift = intArrayOf(1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1)
        val keyPermC = intArrayOf(56, 48, 40, 32, 24, 16, 8, 0, 57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26, 18, 10, 2, 59, 51, 43, 35)
        val keyPermD = intArrayOf(62, 54, 46, 38, 30, 22, 14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 60, 52, 44, 36, 28, 20, 12, 4, 27, 19, 11, 3)
        val keyCompression = intArrayOf(
            13, 16, 10, 23, 0, 4, 2, 27, 14, 5, 20, 9, 22, 18, 11, 3, 25, 7, 15, 6, 26, 19, 12, 1,
            40, 51, 30, 36, 46, 54, 29, 39, 50, 44, 32, 47, 43, 48, 38, 55, 33, 52, 45, 41, 49, 35, 28, 31,
        )
        var c = 0
        for (i in 0 until 28) c = c or bitnum(key, keyPermC[i], 31 - i)
        var d = 0
        for (i in 0 until 28) d = d or bitnum(key, keyPermD[i], 31 - i)
        for (i in 0 until 16) {
            val shift = keyRndShift[i]
            c = ((c shl shift) or (c ushr (28 - shift))) and 0xfffffff0.toInt()
            d = ((d shl shift) or (d ushr (28 - shift))) and 0xfffffff0.toInt()
            val togen = if (mode == 0) 15 - i else i
            for (j in 0 until 24) {
                schedule[togen][j / 8] = schedule[togen][j / 8] or bitnumIntr(c, keyCompression[j], 7 - (j % 8))
            }
            for (j in 24 until 48) {
                schedule[togen][j / 8] = schedule[togen][j / 8] or bitnumIntr(d, keyCompression[j] - 27, 7 - (j % 8))
            }
        }
        return schedule
    }

    private fun tripledesKeySetup(key: ByteArray, mode: Int): Array<Array<IntArray>> {
        fun keyBlock(offset: Int): IntArray = IntArray(8) { key[offset + it].toInt() and 0xFF }
        val key0 = keyBlock(0)
        val key8 = keyBlock(8)
        val key16 = keyBlock(16)
        return if (mode == 1) {
            arrayOf(keySchedule(key0, 1), keySchedule(key8, 0), keySchedule(key16, 1))
        } else {
            arrayOf(keySchedule(key16, 0), keySchedule(key8, 1), keySchedule(key0, 0))
        }
    }

    private fun tripledesCrypt(data: IntArray, keySchedule: Array<Array<IntArray>>): IntArray {
        var temp = data
        for (i in 0 until 3) {
            temp = crypt(temp, keySchedule[i])
        }
        return temp
    }
}
