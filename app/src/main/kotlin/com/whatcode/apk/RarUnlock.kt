package com.whatcode.apk

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * libarchive reads RAR but cannot decrypt it, so a locked archive is first written out again without its encryption
 * (still compressed) and libarchive reads that copy. Handles RAR 5 (AES-256) and RAR 3/4 (AES-128), with locked
 * contents or locked names. The parts of a split archive
 * are joined into one on the way, encrypted or not.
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

    private val PART = Regex(""".*\.part(\d+)\.rar""", RegexOption.IGNORE_CASE)

    /** The parts of the split archive [file] belongs to, from the first up to the first gap, or just [file]. */
    fun volumes(file: File): List<File> {
        val name = file.name
        val part = PART.matchEntire(name)?.groups?.get(1)
        val found = ArrayList<File>()
        if (part != null) {
            val width = part.value.length
            var n = 1
            while (true) {
                val next = File(file.parentFile, name.substring(0, part.range.first) + n.toString().padStart(width, '0') + name.substring(part.range.last + 1))
                if (!next.isFile) break
                found.add(next)
                n++
            }
        } else if (name.endsWith(".rar", ignoreCase = true)) {
            // The older names: x.rar, x.r00 to x.r99, then x.s00 and on.
            val stem = name.dropLast(3)
            val upper = name.endsWith("RAR")
            var n = 0
            while (true) {
                val letter = (if (upper) 'R' else 'r') + n / 100
                val next = File(file.parentFile, stem + letter + (n % 100).toString().padStart(2, '0'))
                if (!next.isFile) break
                if (found.isEmpty()) found.add(file)
                found.add(next)
                n++
            }
        }
        return found.ifEmpty { listOf(file) }
    }

    /** True when [file] says it is one part of a split archive. */
    fun isPart(file: File): Boolean = RandomAccessFile(file, "r").use { f ->
        val start = ByteArray(8)
        if (f.length() < 20) return@use false
        f.readFully(start)
        if (start.contentEquals(RAR5)) {
            val c = Cursor(plain5(f))
            if (c.vint() != 1L) return@use false
            val flags = c.vint()
            if (flags and 1L != 0L) c.vint()
            c.vint() and 1L != 0L
        } else if (start.copyOf(7).contentEquals(RAR4)) {
            f.seek(7)
            val head = ByteArray(7).also { f.readFully(it) }
            head[2].toInt() == 0x73 && num(head, 3, 2) and 0x01L != 0L
        } else {
            false
        }
    }

    /** [checks] as for [Check]; [decrypted] is true when something was encrypted and no longer is. */
    class Result(val checks: Map<String, Check>, val decrypted: Boolean)

    /** What is carried from one block, and one part, to the next. */
    private class State(val password: String, val out: OutputStream, val joined: File, val plain: File) {
        val checks = HashMap<String, Check>()
        var decrypted = false

        /** A file whose data goes on in the next part: its header as the first part has it. */
        var first: ByteArray? = null

        /** The archive says another part follows. */
        var more = false
    }

    /**
     * Writes the parts of an archive to [target] as one archive without encryption. With an empty [password] the parts
     * are only joined, and encrypted files stay so. Throws [PasswordException] for a password that does not fit.
     */
    fun unlock(parts: List<File>, password: String, target: File): Result {
        val joined = File.createTempFile("rar-joined", null)
        val plain = File.createTempFile("rar-plain", null)
        try {
            target.outputStream().buffered().use { out ->
                val state = State(password, out, joined, plain)
                var newer = false
                parts.forEachIndexed { index, part ->
                    RandomAccessFile(part, "r").use { input ->
                        val start = ByteArray(8)
                        input.readFully(start)
                        when {
                            start.contentEquals(RAR5) -> {
                                newer = true
                                if (index == 0) out.write(RAR5)
                                rar5(input, state, index == 0)
                            }
                            start.copyOf(7).contentEquals(RAR4) -> {
                                input.seek(7)
                                if (index == 0) out.write(RAR4)
                                rar4(input, state, index == 0)
                            }
                            else -> throw IOException("This RAR archive cannot be read.")
                        }
                    }
                }
                if (state.more || state.first != null) throw IOException("A part of this split RAR archive is missing.")
                // The end block, once for all the parts.
                if (newer) block5(out, vint(5) + vint(0) + vint(0)) else block4(out, byteArrayOf(0, 0, 0x7B, 0, 0x40, 7, 0))
                return Result(state.checks, state.decrypted)
            }
        } finally {
            joined.delete()
            plain.delete()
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

    private fun rar5(input: RandomAccessFile, state: State, firstPart: Boolean) {
        val cache = HashMap<String, Keys>()
        var headerKey: ByteArray? = null
        state.more = false
        while (input.filePointer < input.length()) {
            val header = headerKey?.let { locked5(input, it) } ?: plain5(input)
            val c = Cursor(header)
            val type = c.vint()
            val flags = c.vint()
            val extraSize = if (flags and 1L != 0L) c.vint() else 0L
            val dataSize = if (flags and 2L != 0L) c.vint() else 0L
            if (dataSize < 0 || dataSize > input.length() - input.filePointer) throw IOException("Damaged RAR archive.")
            when (type) {
                1L -> {
                    val archive = c.vint()
                    // A part's own main block says that it is one; the joined archive is not.
                    if (firstPart) block5(state.out, if (archive and 1L != 0L) vint(1) + vint(0) + vint(archive and 4L) else header)
                    input.seek(input.filePointer + dataSize)
                }
                4L -> {
                    if (state.password.isEmpty()) throw PasswordException(false)
                    if (c.vint() != 0L) throw IOException("This RAR encryption is not supported.")
                    val encFlags = c.vint()
                    val log = c.byte()
                    val salt = c.bytes(16)
                    val check = if (encFlags and 1L != 0L) c.bytes(12) else null
                    headerKey = keys5(state.password, salt, log, check).key
                    state.decrypted = true
                }
                2L -> file5(input, header, flags, dataSize, state, cache)
                5L -> {
                    state.more = c.vint() and 1L != 0L
                    return
                }
                // Comments, quick-open data and the like are left out: nothing here reads them.
                else -> input.seek(input.filePointer + dataSize)
            }
        }
    }

    /** One file header of a RAR 5 archive, taken apart. */
    private class File5(header: ByteArray) {
        val flags: Long
        val fileFlags: Long
        val size: Long
        val attributes: Long
        val mtime: ByteArray
        val crc: ByteArray
        val method: Long
        val os: Long
        val name: ByteArray
        val records = ArrayList<Pair<Long, ByteArray>>()

        init {
            val c = Cursor(header)
            c.vint()
            flags = c.vint()
            val extraSize = if (flags and 1L != 0L) c.vint() else 0L
            if (flags and 2L != 0L) c.vint()
            fileFlags = c.vint()
            size = c.vint()
            attributes = c.vint()
            mtime = if (fileFlags and 2L != 0L) c.bytes(4) else ByteArray(0)
            crc = if (fileFlags and 4L != 0L) c.bytes(4) else ByteArray(0)
            method = c.vint()
            os = c.vint()
            name = c.bytes(c.vint())
            val extraStart = header.size - extraSize.toInt()
            if (extraSize < 0 || extraStart < c.at) throw IOException("Damaged RAR header.")
            c.at = extraStart
            while (c.left > 0) {
                val record = Cursor(c.bytes(c.vint()))
                val kind = record.vint()
                records.add(kind to record.bytes(record.left.toLong()))
            }
        }

        val lock get() = records.firstOrNull { it.first == 1L }?.second
    }

    private fun file5(input: RandomAccessFile, header: ByteArray, flags: Long, dataSize: Long, state: State, cache: HashMap<String, Keys>) {
        val before = flags and 0x08L != 0L
        val after = flags and 0x10L != 0L
        if (before != (state.first != null)) throw IOException("A part of this split RAR archive is missing.")
        val first = File5(state.first ?: header)
        val open = first.lock != null && state.password.isNotEmpty()
        if (!before && !after && !open) {
            block5(state.out, header)
            copy(input, state.out, dataSize)
            return
        }
        if (!before) state.joined.writeBytes(ByteArray(0))
        FileOutputStream(state.joined, true).use { copy(input, it, dataSize) }
        if (after) {
            if (!before) state.first = header
            return
        }
        state.first = null
        // The last part has the checksum of the whole file; the first one has what unlocks it.
        val last = File5(header)
        var fileFlags = last.fileFlags
        var crc = last.crc
        var data = state.joined
        var length = data.length()
        var mixed = false
        if (open) {
            val e = Cursor(first.lock!!)
            if (e.vint() != 0L) throw IOException("This RAR encryption is not supported.")
            val encFlags = e.vint()
            val log = e.byte()
            val salt = e.bytes(16)
            val iv = e.bytes(16)
            val check = if (encFlags and 1L != 0L) e.bytes(12) else null
            val keys = cache.getOrPut("$log:${salt.joinToString()}:${check?.joinToString()}") { keys5(state.password, salt, log, check) }
            mixed = encFlags and 2L != 0L
            if (mixed && crc.size == 4) {
                state.checks[String(last.name, Charsets.UTF_8)] = Check(num(crc, 0, 4), keys.hashKey)
                crc = ByteArray(0)
                fileFlags = fileFlags and 4L.inv()
            }
            RandomAccessFile(state.joined, "r").use { decrypt(it, it.length(), cipher(keys.key, iv), state.plain) }
            data = state.plain
            val stored = (last.method shr 7) and 7L == 0L
            length = if (stored) minOf(last.size, data.length()) else packedEnd(data)
            state.decrypted = true
        }

        val fields = ByteArrayOutputStream()
        for (part in listOf(vint(fileFlags), vint(last.size), vint(last.attributes), last.mtime, crc, vint(last.method), vint(last.os), vint(last.name.size.toLong()), last.name)) {
            fields.write(part)
        }
        // A file that stays encrypted keeps what says how, from the first part.
        val kept = if (!open && first.lock != null) last.records.filter { it.first != 1L } + (1L to first.lock!!) else last.records
        val extra = ByteArrayOutputStream()
        for ((kind, record) in kept) {
            // The encryption record goes with the encryption; so does a file hash that is mixed with the password.
            if (open && (kind == 1L || (kind == 2L && mixed))) continue
            val body = vint(kind) + record
            extra.write(vint(body.size.toLong()))
            extra.write(body)
        }
        // Not "goes on from" or "goes on in" any more.
        val newFlags = ((flags and 0x18L.inv()) or 2L).let { if (extra.size() > 0) it or 1L else it and 1L.inv() }
        var made = vint(2) + vint(newFlags)
        if (extra.size() > 0) made += vint(extra.size().toLong())
        made += vint(length)
        block5(state.out, made + fields.toByteArray() + extra.toByteArray())
        append(data, state.out, length)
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

    class Key4(val key: ByteArray, val iv: ByteArray)

    /** RAR's own key stretching of the password and [salt]. */
    fun keys4(password: String, salt: ByteArray): Key4 {
        // Hashing a long one writes over it (see Rar3Sha1), and every round goes on from what the last one left.
        val seed = password.toByteArray(Charsets.UTF_16LE) + salt
        val sha = Rar3Sha1()
        val iv = ByteArray(16)
        val counter = ByteArray(3)
        for (i in 0 until 0x40000) {
            sha.update(seed, overwrite = true)
            for (b in 0..2) counter[b] = (i shr (b * 8)).toByte()
            sha.update(counter)
            if (i % 0x4000 == 0) iv[i / 0x4000] = sha.digest()[19]
        }
        val digest = sha.digest()
        return Key4(ByteArray(16) { digest[it / 4 * 4 + 3 - it % 4] }, iv)
    }

    private fun rar4(input: RandomAccessFile, state: State, firstPart: Boolean) {
        val cache = HashMap<String, Key4>()
        fun keys(salt: ByteArray) = cache.getOrPut(salt.joinToString()) { keys4(state.password, salt) }
        var namesLocked = false
        state.more = false
        while (input.length() - input.filePointer >= 7) {
            val header = if (namesLocked) {
                val salt = ByteArray(8).also { input.readFully(it) }
                val k = keys(salt)
                val cipher = cipher(k.key, k.iv)
                val first = cipher.update(ByteArray(16).also { input.readFully(it) })
                val size = num(first, 5, 2).toInt()
                val total = (size + 15) / 16 * 16
                // A wrong password makes the size nonsense, often one that runs past the end.
                if (size < 7 || total - 16 > input.length() - input.filePointer) throw PasswordException(true)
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
            if ((type == 0x74 || type == 0x7A) && flags and 0x100 != 0) data = data or (num(header, 32, 4) shl 32)
            if (data < 0 || data > input.length() - input.filePointer) throw IOException("Damaged RAR archive.")
            when (type) {
                0x73 -> {
                    namesLocked = flags and 0x80 != 0
                    if (namesLocked) {
                        if (state.password.isEmpty()) throw PasswordException(false)
                        state.decrypted = true
                    }
                    // Without "locked names", "part of a split archive" and "its first part".
                    put(header, 3, (flags and 0x181.inv()).toLong(), 2)
                    if (firstPart) block4(state.out, header)
                }
                0x74 -> file4(input, header, flags, data, state, ::keys)
                // The end block of a part; it says whether another follows.
                0x7B -> {
                    state.more = flags and 0x01 != 0
                    return
                }
                else -> input.seek(input.filePointer + data)
            }
        }
    }

    private fun file4(input: RandomAccessFile, header: ByteArray, flags: Int, data: Long, state: State, keys: (ByteArray) -> Key4) {
        val before = flags and 0x01 != 0
        val after = flags and 0x02 != 0
        if (before != (state.first != null)) throw IOException("A part of this split RAR archive is missing.")
        val open = flags and 0x04 != 0 && state.password.isNotEmpty()
        if (!before && !after && !open) {
            block4(state.out, header)
            copy(input, state.out, data)
            return
        }
        if (!before) state.joined.writeBytes(ByteArray(0))
        FileOutputStream(state.joined, true).use { copy(input, it, data) }
        if (after) {
            if (!before) state.first = header
            return
        }
        val first = state.first ?: header
        state.first = null
        var source = state.joined
        var length = source.length()
        var plain = header.copyOf()
        var clear = 0x03
        val large = flags and 0x100 != 0
        if (open) {
            if (flags and 0x400 == 0) throw IOException("This RAR encryption is too old to unlock.")
            fun saltAt(h: ByteArray): Int {
                val nameAt = if (num(h, 3, 2) and 0x100L != 0L) 40 else 32
                if (h.size < nameAt) throw IOException("Damaged RAR header.")
                val at = nameAt + num(h, 26, 2).toInt()
                if (at + 8 > h.size) throw IOException("Damaged RAR header.")
                return at
            }
            val from = saltAt(first)
            val k = keys(first.copyOfRange(from, from + 8))
            RandomAccessFile(source, "r").use { decrypt(it, it.length(), cipher(k.key, k.iv), state.plain) }
            source = state.plain
            var size = num(header, 11, 4)
            if (large) size = size or (num(header, 36, 4) shl 32)
            val stored = header[25].toInt() == 0x30
            length = if (stored) minOf(size, source.length()) else source.length()
            val at = saltAt(header)
            plain = header.copyOfRange(0, at) + header.copyOfRange(at + 8, header.size)
            clear = 0x407
            state.decrypted = true
        }
        if (!large && length > 0xFFFFFFFFL) throw IOException("This split RAR archive cannot be joined.")
        put(plain, 3, (flags and clear.inv()).toLong(), 2)
        put(plain, 5, plain.size.toLong(), 2)
        put(plain, 7, length and 0xFFFFFFFFL, 4)
        if (large) put(plain, 32, length ushr 32, 4)
        block4(state.out, plain)
        append(source, state.out, length)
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
                JoinCache.tick(0)
            }
        }
    }

    /** [counted] is false for scratch data, whose bytes were counted when they were read from the part. */
    private fun copy(input: RandomAccessFile, out: OutputStream, size: Long, counted: Boolean = true) {
        val buffer = ByteArray(64 * 1024)
        var left = size
        while (left > 0) {
            val n = minOf(left, buffer.size.toLong()).toInt()
            input.readFully(buffer, 0, n)
            out.write(buffer, 0, n)
            left -= n
            JoinCache.tick(if (counted) n.toLong() else 0L)
        }
    }

    private fun append(file: File, out: OutputStream, size: Long) = RandomAccessFile(file, "r").use { copy(it, out, size, counted = false) }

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
