package com.lin0721.linmusic.core.qq

import java.security.MessageDigest
import java.util.Base64

// QQ 音乐签名与哈希算法（严格对照 L-1124/QQMusicApi utils/common.py 与 algorithms/sign.py）
object QqSigner {
    private const val HASH33_MASK = 0x7FFFFFFFL
    private val PART_1_INDEXES = intArrayOf(23, 14, 6, 36, 16, 7, 19)
    private val PART_2_INDEXES = intArrayOf(16, 1, 32, 12, 19, 27, 8, 5)
    private val SCRAMBLE_VALUES = intArrayOf(
        89, 39, 179, 150, 218, 82, 58, 252, 177, 52,
        186, 123, 120, 64, 242, 133, 143, 161, 121, 179
    )

    // 按位掩码复现 Python 任意精度整数 hash33 的低 31 位结果
    fun hash33(input: String, seed: Int = 0): Int {
        var h = seed.toLong()
        for (c in input) {
            h = ((h shl 5) + h + c.code.toLong()) and HASH33_MASK
        }
        return h.toInt()
    }

    fun zzcSign(payload: String): String = zzcSign(payload.toByteArray(Charsets.UTF_8))

    fun zzcSign(payload: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(payload)
        val hex = buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append(HEX_CHARS[v ushr 4])
                append(HEX_CHARS[v and 0x0F])
            }
        }
        val part1 = buildString(PART_1_INDEXES.size) {
            for (idx in PART_1_INDEXES) append(hex[idx])
        }
        val part2 = buildString(PART_2_INDEXES.size) {
            for (idx in PART_2_INDEXES) append(hex[idx])
        }
        val part3 = ByteArray(SCRAMBLE_VALUES.size) { i ->
            (SCRAMBLE_VALUES[i] xor (digest[i].toInt() and 0xFF)).toByte()
        }
        val b64 = Base64.getEncoder()
            .encodeToString(part3)
            .replace("\\", "")
            .replace("/", "")
            .replace("+", "")
            .replace("=", "")
        return "zzc$part1$b64$part2".lowercase()
    }

    private const val HEX_CHARS = "0123456789ABCDEF"
}
