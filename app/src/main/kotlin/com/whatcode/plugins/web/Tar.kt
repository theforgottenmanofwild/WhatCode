package com.whatcode.plugins.web

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Just enough of tar to hand a folder of files to a build and to read its result back, in memory. Only plain files are
 * read: links and devices are left out, so nothing in an archive can point anywhere. No Android here (unit tested).
 */
object Tar {

    private const val BLOCK = 512

    fun write(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((name, data) in files) {
            val bytes = name.toByteArray(Charsets.UTF_8)
            if (bytes.size > 100) {
                // The GNU way of carrying a long name: an entry of its own in front.
                val long = bytes + 0.toByte()
                entry(out, "././@LongLink".toByteArray(), long, 'L')
            }
            entry(out, bytes.copyOf(minOf(bytes.size, 100)), data, '0')
        }
        out.write(ByteArray(BLOCK * 2))
        return out.toByteArray()
    }

    private fun entry(out: ByteArrayOutputStream, name: ByteArray, data: ByteArray, type: Char) {
        val h = ByteArray(BLOCK)
        fun put(at: Int, value: ByteArray) = value.copyInto(h, at)
        fun octal(at: Int, width: Int, value: Long) = put(at, value.toString(8).padStart(width - 1, '0').toByteArray())
        put(0, name)
        // Every file may be run: a zip does not say which were scripts.
        octal(100, 8, 0b111_101_101)
        octal(108, 8, 0)
        octal(116, 8, 0)
        octal(124, 12, data.size.toLong())
        octal(136, 12, 946_684_800)
        put(148, "        ".toByteArray())
        h[156] = type.code.toByte()
        put(257, "ustar\u000000".toByteArray())
        octal(148, 7, h.sumOf { it.toInt() and 0xFF }.toLong())
        out.write(h)
        out.write(data)
        out.write(ByteArray((BLOCK - data.size % BLOCK) % BLOCK))
    }

    /** The plain files in [tar] by name, at most [maxFiles] of them. */
    fun read(tar: ByteArray, maxFiles: Int): LinkedHashMap<String, ByteArray> {
        val files = LinkedHashMap<String, ByteArray>()
        var at = 0
        var longName: String? = null
        while (at + BLOCK <= tar.size) {
            if (tar[at] == 0.toByte()) break
            fun text(from: Int, length: Int): String {
                var end = at + from
                while (end < at + from + length && tar[end] != 0.toByte()) end++
                return String(tar, at + from, end - at - from, Charsets.UTF_8)
            }
            val size = text(124, 12).trim().toLongOrNull(8) ?: throw IOException("The archive is damaged.")
            val start = at + BLOCK
            if (size < 0 || size > tar.size - start) throw IOException("The archive is damaged.")
            val data = tar.copyOfRange(start, start + size.toInt())
            val type = tar[at + 156].toInt().toChar()
            val prefix = if (text(257, 6) == "ustar") text(345, 155) else ""
            val name = longName ?: text(0, 100).let { if (prefix.isEmpty()) it else "$prefix/$it" }
            longName = null
            when (type) {
                'L' -> longName = String(data, Charsets.UTF_8).trimEnd('\u0000')
                'x' -> longName = paxPath(String(data, Charsets.UTF_8))
                '0', '\u0000' -> {
                    val clean = name.removePrefix("./")
                    if (clean.isNotEmpty() && !clean.endsWith('/')) {
                        if (files.size >= maxFiles) throw IOException("The build made more than $maxFiles files.")
                        files[clean] = data
                    }
                }
            }
            at = start + (size.toInt() + BLOCK - 1) / BLOCK * BLOCK
        }
        return files
    }

    /** The `path=` record of a pax header, or null. A record is "length key=value\n". */
    private fun paxPath(text: String): String? =
        text.split('\n').firstNotNullOfOrNull { line -> line.substringAfter(' ', "").takeIf { it.startsWith("path=") }?.removePrefix("path=") }
}
