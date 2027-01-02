package com.whatcode.apk

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * libarchive reads RAR but cannot decrypt it, so a locked archive is first written out again without its encryption
 * (still compressed) and libarchive reads that copy. Handles RAR 5 (AES-256) and RAR 3/4 (AES-128), with locked
 * contents or locked names. Split archives are not handled.
 */
internal object RarUnlock {

    /** What a RAR 5 file must check out against when its stored checksum was mixed with the password. */
    class Check(val crc: Long, private val key: ByteArray) {
        fun matches(actual: Long): Boolean {
            val digest = hmac(key).doFinal(le(actual, 4))
            var mixed = 0L
            for (i in digest.indices) mixed = mixed xor ((digest[i].toLong() and 0xFF) shl (i % 4 * 8))
            return mixed == crc
        }
    }

    private val RAR4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
    private val RAR5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
    private const val MAX_HEADER = 2 * 1024 * 1024
    private const val MAX_KDF = 24

    /** True when even the names need the password. */
    fun namesLocked(file: File): Boolean = RandomAccessFile(file, "r").use { f ->
        val start = ByteArray(8)
        if (f.length() < 20) return@use false
        f.readFully(start)
        if (start.contentEquals(RAR5)) {
            f.skipBytes(4)
            readVint(f)
            readVint(f) == 4L
        } else if (start.copyOf(7).contentEquals(RAR4)) {
            f.seek(7)
            val head = ByteArray(7).also { f.readFully(it) }
            head[2].toInt() == 0x73 && num(head, 3, 2) and 0x80L != 0L
        } else {
            false
        }
    }

    /**
     * Writes [source] to [target] without encryption. Returns the checks for the RAR 5 files whose checksums only
     * make sense with the password, by name. Throws [PasswordException] for a password that does not fit.
     */
    fun unlock(source: File, password: String, target: File): Map<String, Check> {
        val scratch = File.createTempFile("rar-part", null)
        try {
            RandomAccessFile(source, "r").use { input ->
                target.outputStream().buffered().use { out ->
                    val start = ByteArray(8)
                    input.readFully(start)
                    return when {
                        start.contentEquals(RAR5) -> rar5(input, password, out, scratch)
                        start.copyOf(7).contentEquals(RAR4) -> {
                            input.seek(7)
                            rar4(input, password, out, scratch)
                            emptyMap()
                        }
                        else -> throw IOException("This RAR archive cannot be unlocked.")
                    }
                }
            }
        } finally {
            scratch.delete()
        }
    }

    // ---------- RAR 5 ----------

    private class Keys(val key: ByteArray, val hashKey: ByteArray)

    private class Cursor(val b: ByteArray, var at: Int = 0) {
        val left get() = b.size - at
        fun byte(): Int {
            if (at >= b.size) throw IOException("Damaged RAR header.")
            return b[at++].toInt() and 0xFF
        }

        fun vint(): Long {
            var value = 0L
            for (shift in 0 until 64 step 7) {
                val next = byte()
                value = value or ((next and 0x7F).toLong() shl shift)
                if (next and 0x80 == 0) return value
            }
            throw IOException("Damaged RAR header.")
        }

        fun bytes(n: Long): ByteArray {
            if (n < 0 || n > left) throw IOException("Damaged RAR header.")
            return b.copyOfRange(at, at + n.toInt()).also { at += n.toInt() }
        }
    }

    private fun readVint(f: RandomAccessFile): Long {
        var value = 0L
        for (shift in 0 until 64 step 7) {
            val next = f.readUnsignedByte()
            value = value or ((next and 0x7F).toLong() shl shift)
            if (next and 0x80 == 0) return value
        }
        throw IOException("Damaged RAR header.")
    }

    private fun vint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var rest = value
        do {
            val more = rest ushr 7 != 0L
            out.write((rest and 0x7F).toInt() or if (more) 0x80 else 0)
            rest = rest ushr 7
        } while (more)
        return out.toByteArray()
    }

    /** PBKDF2-HMAC-SHA256, with RAR's two extra values taken 16 and 32 rounds after the key. */
    private fun keys5(password: String, salt: ByteArray, log: Int, check: ByteArray?): Keys {
        if (log > MAX_KDF) throw IOException("This RAR archive asks for too much work to unlock.")
        val mac = hmac(password.toByteArray(Charsets.UTF_8))
        mac.update(salt)
        var round = mac.doFinal(byteArrayOf(0, 0, 0, 1))
        val total = round.copyOf()
        val values = ArrayList<ByteArray>(3)
        var rounds = (1 shl log) - 1
        repeat(3) {
            repeat(rounds) {
                round = mac.doFinal(round)
                for (i in total.indices) total[i] = (total[i].toInt() xor round[i].toInt()).toByte()
            }
            values.add(total.copyOf())
            rounds = 16
        }
        if (check != null) {
            val folded = ByteArray(8)
            for (i in values[2].indices) folded[i % 8] = (folded[i % 8].toInt() xor values[2][i].toInt()).toByte()
            if (!folded.contentEquals(check.copyOf(8))) throw PasswordException(true)
        }
        return Keys(values[0], values[1])
    }

    private fun rar5(input: RandomAccessFile, password: String, out: OutputStream, scratch: File): Map<String, Check> {
        out.write(RAR5)
        val checks = HashMap<String, Check>()
        val cache = HashMap<String, Keys>()
        var headerKey: ByteArray? = null
        while (input.filePointer < input.length()) {
            val header = headerKey?.let { locked5(input, it) } ?: plain5(input)
            val c = Cursor(header)
            val type = c.vint()
            val flags = c.vint()
            val extraSize = if (flags and 1L != 0L) c.vint() else 0L
            val dataSize = if (flags and 2L != 0L) c.vint() else 0L
            if (dataSize < 0 || dataSize > input.length() - input.filePointer) throw IOException("Damaged RAR archive.")
            if (flags and 0x18L != 0L) throw IOException("RAR archives split into parts aren't supported.")
            when (type) {
                4L -> {
                    if (c.vint() != 0L) throw IOException("This RAR encryption is not supported.")
                    val encFlags = c.vint()
                    val log = c.byte()
                    val salt = c.bytes(16)
                    val check = if (encFlags and 1L != 0L) c.bytes(12) else null
                    headerKey = keys5(password, salt, log, check).key
                }
                // Comments, quick-open data and the like are left out: nothing here reads them.
                3L -> input.seek(input.filePointer + dataSize)
                2L -> file5(input, c, flags, extraSize, dataSize, password, out, scratch, cache, checks)
                else -> {
                    block5(out, header)
                    copy(input, out, dataSize)
                }
            }
            if (type == 5L) break
        }
        return checks
    }

    private fun file5(
        input: RandomAccessFile, c: Cursor, flags: Long, extraSize: Long, dataSize: Long, password: String,
        out: OutputStream, scratch: File, cache: HashMap<String, Keys>, checks: HashMap<String, Check>,
    ) {
        var fileFlags = c.vint()
        val size = c.vint()
        val attributes = c.vint()
        val mtime = if (fileFlags and 2L != 0L) c.bytes(4) else ByteArray(0)
        var crc = if (fileFlags and 4L != 0L) c.bytes(4) else ByteArray(0)
        val method = c.vint()
        val os = c.vint()
        val name = c.bytes(c.vint())
        val extraStart = c.b.size - extraSize.toInt()
        if (extraSize < 0 || extraStart < c.at) throw IOException("Damaged RAR header.")
        val records = ArrayList<Pair<Long, ByteArray>>()
        c.at = extraStart
        while (c.left > 0) {
            val record = Cursor(c.bytes(c.vint()))
            val kind = record.vint()
            records.add(kind to record.bytes(record.left.toLong()))
        }
        val lock = records.firstOrNull { it.first == 1L }?.second
        if (lock == null) {
            block5(out, c.b)
            copy(input, out, dataSize)
            return
        }
        val e = Cursor(lock)
        if (e.vint() != 0L) throw IOException("This RAR encryption is not supported.")
        val encFlags = e.vint()
        val log = e.byte()
        val salt = e.bytes(16)
        val iv = e.bytes(16)
        val check = if (encFlags and 1L != 0L) e.bytes(12) else null
        val keys = cache.getOrPut("$log:${salt.joinToString()}:${check?.joinToString()}") { keys5(password, salt, log, check) }
        val mixed = encFlags and 2L != 0L
        if (mixed && crc.size == 4) {
            checks[String(name, Charsets.UTF_8)] = Check(num(crc, 0, 4), keys.hashKey)
            crc = ByteArray(0)
            fileFlags = fileFlags and 4L.inv()
        }
        decrypt(input, dataSize, cipher(keys.key, iv), scratch)
        val stored = (method shr 7) and 7L == 0L
        val length = if (stored) minOf(size, scratch.length()) else packedEnd(scratch)

        val fields = ByteArrayOutputStream()
        for (part in listOf(vint(fileFlags), vint(size), vint(attributes), mtime, crc, vint(method), vint(os), vint(name.size.toLong()), name)) {
            fields.write(part)
        }
        val extra = ByteArrayOutputStream()
        for ((kind, data) in records) {
            // The encryption record goes; so does a file hash that is mixed with the password.
            if (kind == 1L || (kind == 2L && mixed)) continue
            val body = vint(kind) + data
            extra.write(vint(body.size.toLong()))
            extra.write(body)
        }
        val newFlags = (flags or 2L).let { if (extra.size() > 0) it or 1L else it and 1L.inv() }
        var header = vint(2) + vint(newFlags)
        if (extra.size() > 0) header += vint(extra.size().toLong())
        header += vint(length)
        block5(out, header + fields.toByteArray() + extra.toByteArray())
        append(scratch, out, length)
    }

    /** Where the compressed data of a RAR 5 file really ends: what follows is the padding of the cipher. */
    private fun packedEnd(file: File): Long = RandomAccessFile(file, "r").use { f ->
        var at = 0L
        while (at + 3 <= f.length()) {
            f.seek(at)
            val flags = f.readUnsignedByte()
            val sum = f.readUnsignedByte()
            val count = ((flags shr 3) and 3) + 1
            if (count == 4) break
            var size = 0L
            var expect = 0x5A xor flags
            for (i in 0 until count) {
                val next = f.readUnsignedByte()
                size = size or (next.toLong() shl (i * 8))
                expect = expect xor next
            }
            if (expect != sum) break
            at += 2 + count + size
            if (flags and 0x40 != 0 && at <= f.length()) return@use at
        }
        throw PasswordException(true)
    }

    private fun plain5(input: RandomAccessFile): ByteArray {
        val crc = ByteArray(4).also { input.readFully(it) }
        val size = readVint(input)
        if (size < 2 || size > MAX_HEADER) throw IOException("Damaged RAR header.")
        val header = ByteArray(size.toInt()).also { input.readFully(it) }
        if (crc32(vint(size), header) != num(crc, 0, 4)) throw IOException("Damaged RAR header.")
        return header
    }

    private fun locked5(input: RandomAccessFile, key: ByteArray): ByteArray {
        val iv = ByteArray(16).also { input.readFully(it) }
        val cipher = cipher(key, iv)
        val first = cipher.update(ByteArray(16).also { input.readFully(it) })
        val c = Cursor(first, 4)
        val size = c.vint()
        if (size < 2 || size > MAX_HEADER) throw PasswordException(true)
        val total = (c.at + size.toInt() + 15) / 16 * 16
        val plain = if (total > 16) first + cipher.update(ByteArray(total - 16).also { input.readFully(it) }) else first
        val header = plain.copyOfRange(c.at, c.at + size.toInt())
        if (crc32(plain.copyOfRange(4, c.at), header) != num(plain, 0, 4)) throw PasswordException(true)
        return header
    }

    private fun block5(out: OutputStream, header: ByteArray) {
        val size = vint(header.size.toLong())
        out.write(le(crc32(size, header), 4))
        out.write(size)
        out.write(header)
    }

    // ---------- RAR 3 and 4 ----------

    private class Key4(val key: ByteArray, val iv: ByteArray)

    /** RAR's own key stretching. Passwords over 28 characters are stretched differently by RAR and do not open. */
    private fun keys4(password: String, salt: ByteArray): Key4 {
        val seed = password.toByteArray(Charsets.UTF_16LE) + salt
        val sha = MessageDigest.getInstance("SHA-1")
        val iv = ByteArray(16)
        val counter = ByteArray(3)
        for (i in 0 until 0x40000) {
            sha.update(seed)
            for (b in 0..2) counter[b] = (i shr (b * 8)).toByte()
            sha.update(counter)
            if (i % 0x4000 == 0) iv[i / 0x4000] = (sha.clone() as MessageDigest).digest()[19]
        }
        val digest = sha.digest()
        return Key4(ByteArray(16) { digest[it / 4 * 4 + 3 - it % 4] }, iv)
    }

    private fun rar4(input: RandomAccessFile, password: String, out: OutputStream, scratch: File) {
        out.write(RAR4)
        val cache = HashMap<String, Key4>()
        fun keys(salt: ByteArray) = cache.getOrPut(salt.joinToString()) { keys4(password, salt) }
        var namesLocked = false
        while (input.length() - input.filePointer >= 7) {
            val header = if (namesLocked) {
                val salt = ByteArray(8).also { input.readFully(it) }
                val k = keys(salt)
                val cipher = cipher(k.key, k.iv)
                val first = cipher.update(ByteArray(16).also { input.readFully(it) })
                val size = num(first, 5, 2).toInt()
                if (size < 7) throw PasswordException(true)
                val total = (size + 15) / 16 * 16
                val plain = if (total > 16) first + cipher.update(ByteArray(total - 16).also { input.readFully(it) }) else first
                plain.copyOf(size)
            } else {
                val start = ByteArray(7).also { input.readFully(it) }
                val size = num(start, 5, 2).toInt()
                if (size < 7) throw IOException("Damaged RAR header.")
                start + ByteArray(size - 7).also { input.readFully(it) }
            }
            val type = header[2].toInt() and 0xFF
            val flags = num(header, 3, 2).toInt()
            // Some block kinds have a checksum of only part of themselves, so only the ones read here are checked.
            if (namesLocked && (type == 0x74 || type == 0x7B) && crc32(header.copyOfRange(2, header.size)) and 0xFFFF != num(header, 0, 2)) {
                throw PasswordException(true)
            }
            var data = if (flags and 0x8000 != 0 || type == 0x74 || type == 0x7A) {
                if (header.size < 11) throw IOException("Damaged RAR header.")
                num(header, 7, 4)
            } else {
                0L
            }
            val large = (type == 0x74 || type == 0x7A) && flags and 0x100 != 0
            if (large) data = data or (num(header, 32, 4) shl 32)
            if (data < 0 || data > input.length() - input.filePointer) throw IOException("Damaged RAR archive.")
            when {
                type == 0x73 -> {
                    namesLocked = flags and 0x80 != 0
                    header[3] = (header[3].toInt() and 0x7F).toByte()
                    block4(out, header)
                }
                type == 0x74 && flags and 0x03 != 0 -> throw IOException("RAR archives split into parts aren't supported.")
                type == 0x74 && flags and 0x04 != 0 -> file4(input, header, flags, data, large, ::keys, out, scratch)
                type == 0x74 -> {
                    block4(out, header)
                    copy(input, out, data)
                }
                // The end block, and everything after it.
                type == 0x7B -> {
                    block4(out, header)
                    return
                }
                else -> input.seek(input.filePointer + data)
            }
        }
    }

    private fun file4(
        input: RandomAccessFile, header: ByteArray, flags: Int, data: Long, large: Boolean,
        keys: (ByteArray) -> Key4, out: OutputStream, scratch: File,
    ) {
        if (flags and 0x400 == 0) throw IOException("This RAR encryption is too old to unlock.")
        val nameAt = if (large) 40 else 32
        if (header.size < nameAt) throw IOException("Damaged RAR header.")
        val saltAt = nameAt + num(header, 26, 2).toInt()
        if (saltAt + 8 > header.size) throw IOException("Damaged RAR header.")
        val k = keys(header.copyOfRange(saltAt, saltAt + 8))
        decrypt(input, data, cipher(k.key, k.iv), scratch)
        var size = num(header, 11, 4)
        if (large) size = size or (num(header, 36, 4) shl 32)
        val stored = header[25].toInt() == 0x30
        val length = if (stored) minOf(size, scratch.length()) else scratch.length()
        val plain = header.copyOfRange(0, saltAt) + header.copyOfRange(saltAt + 8, header.size)
        put(plain, 3, (flags and 0x404.inv()).toLong(), 2)
        put(plain, 5, plain.size.toLong(), 2)
        put(plain, 7, length and 0xFFFFFFFFL, 4)
        if (large) put(plain, 32, length ushr 32, 4)
        block4(out, plain)
        append(scratch, out, length)
    }

    private fun block4(out: OutputStream, header: ByteArray) {
        put(header, 0, crc32(header.copyOfRange(2, header.size)) and 0xFFFF, 2)
        out.write(header)
    }

    // ---------- shared ----------

    private fun hmac(key: ByteArray): Mac = Mac.getInstance("HmacSHA256").apply {
        // An empty password never gets here, so the key is never empty.
        init(SecretKeySpec(key, "HmacSHA256"))
    }

    private fun cipher(key: ByteArray, iv: ByteArray): Cipher =
        Cipher.getInstance("AES/CBC/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)) }

    private fun decrypt(input: RandomAccessFile, size: Long, cipher: Cipher, target: File) {
        if (size % 16 != 0L) throw IOException("Damaged RAR archive.")
        target.outputStream().use { out ->
            val buffer = ByteArray(64 * 1024)
            var left = size
            while (left > 0) {
                val n = minOf(left, buffer.size.toLong()).toInt()
                input.readFully(buffer, 0, n)
                cipher.update(buffer, 0, n)?.let { out.write(it) }
                left -= n
            }
        }
    }

    private fun copy(input: RandomAccessFile, out: OutputStream, size: Long) {
        val buffer = ByteArray(64 * 1024)
        var left = size
        while (left > 0) {
            val n = minOf(left, buffer.size.toLong()).toInt()
            input.readFully(buffer, 0, n)
            out.write(buffer, 0, n)
            left -= n
        }
    }

    private fun append(file: File, out: OutputStream, size: Long) = RandomAccessFile(file, "r").use { copy(it, out, size) }

    private fun crc32(vararg parts: ByteArray): Long = CRC32().apply { parts.forEach { update(it) } }.value

    private fun num(b: ByteArray, at: Int, count: Int): Long {
        var value = 0L
        for (i in 0 until count) value = value or ((b[at + i].toLong() and 0xFF) shl (i * 8))
        return value
    }

    private fun put(b: ByteArray, at: Int, value: Long, count: Int) {
        for (i in 0 until count) b[at + i] = (value ushr (i * 8)).toByte()
    }

    private fun le(value: Long, count: Int) = ByteArray(count).also { put(it, 0, value, count) }
}
