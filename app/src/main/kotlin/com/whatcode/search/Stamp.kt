package com.whatcode.search

import java.util.zip.CRC32

/**
 * What a file's bytes are, boiled down to their count and a checksum, so that "has it changed since I looked?" can be
 * answered without keeping the file. No Android here.
 */
data class Stamp(val size: Int, val crc: Long) {
    companion object {
        fun of(bytes: ByteArray): Stamp {
            val c = CRC32()
            c.update(bytes, 0, bytes.size)
            return Stamp(bytes.size, c.value)
        }
    }
}
