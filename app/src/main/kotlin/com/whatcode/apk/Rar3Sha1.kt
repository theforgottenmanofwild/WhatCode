package com.whatcode.apk

/**
 * SHA-1 as RAR 3 and 4 run it to turn a password into a key. It differs from SHA-1 in one way: each whole 64-byte block
 * it takes straight from the caller's array is overwritten there with the last 16 words of the block's schedule. That
 * only happens to passwords of 29 characters or more, which then open only if it is done too. MessageDigest cannot.
 */
internal class Rar3Sha1 {
    private val state = intArrayOf(0x67452301, 0xEFCDAB89.toInt(), 0x98BADCFE.toInt(), 0x10325476, 0xC3D2E1F0.toInt())
    private val buffer = ByteArray(64)
    private val words = IntArray(80)
    private var count = 0L

    /** Adds [data]; with [overwrite], changes it the way RAR does. */
    fun update(data: ByteArray, overwrite: Boolean = false) {
        var at = (count and 63).toInt()
        count += data.size
        var i = 0
        if (at + data.size > 63) {
            i = 64 - at
            data.copyInto(buffer, at, 0, i)
            transform(buffer, 0)
            while (i + 63 < data.size) {
                transform(data, i)
                if (overwrite) {
                    for (k in 0 until 16) {
                        for (b in 0..3) data[i + k * 4 + b] = (words[64 + k] ushr (b * 8)).toByte()
                    }
                }
                i += 64
            }
            at = 0
        }
        data.copyInto(buffer, at, i, data.size)
    }

    /** The digest of what was added so far; more can still be added. */
    fun digest(): ByteArray {
        val end = Rar3Sha1()
        state.copyInto(end.state)
        buffer.copyInto(end.buffer)
        end.count = count
        val used = (count and 63).toInt()
        val padding = ByteArray((if (used < 56) 56 else 120) - used + 8)
        padding[0] = 0x80.toByte()
        val bits = count * 8
        for (b in 0..7) padding[padding.size - 1 - b] = (bits ushr (b * 8)).toByte()
        end.update(padding)
        return ByteArray(20) { (end.state[it / 4] ushr (24 - it % 4 * 8)).toByte() }
    }

    private fun transform(block: ByteArray, from: Int) {
        for (i in 0 until 16) {
            var word = 0
            for (b in 0..3) word = (word shl 8) or (block[from + i * 4 + b].toInt() and 0xFF)
            words[i] = word
        }
        for (i in 16 until 80) words[i] = (words[i - 3] xor words[i - 8] xor words[i - 14] xor words[i - 16]).rotateLeft(1)
        var a = state[0]
        var b = state[1]
        var c = state[2]
        var d = state[3]
        var e = state[4]
        for (i in 0 until 80) {
            val mix = when {
                i < 20 -> ((b and (c xor d)) xor d) + 0x5A827999
                i < 40 -> (b xor c xor d) + 0x6ED9EBA1
                i < 60 -> (((b or c) and d) or (b and c)) + 0x8F1BBCDC.toInt()
                else -> (b xor c xor d) + 0xCA62C1D6.toInt()
            }
            val next = a.rotateLeft(5) + mix + e + words[i]
            e = d
            d = c
            c = b.rotateLeft(30)
            b = a
            a = next
        }
        state[0] += a
        state[1] += b
        state[2] += c
        state[3] += d
        state[4] += e
    }
}
