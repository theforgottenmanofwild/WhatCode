package com.whatcode.apk

import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32

/** The entry points of the RAR reader in rar/ (libwcrar.so). Only [RarReader] calls them. */
internal object RarNative {
    init {
        val path = System.getProperty("rar.path")
        if (path != null) System.load(path) else System.loadLibrary("wcrar")
    }

    external fun open(path: ByteArray): Long
    external fun next(handle: Long, info: LongArray): ByteArray?
    external fun read(handle: Long, buffer: ByteArray, off: Int, len: Int): Int
    external fun close(handle: Long)
}

/** RAR 4 and 5 through libarchive: read from the start. A locked or split archive is read from one unlocked, joined copy ([RarUnlock]). Experimental. */
internal class RarReader(private val file: File, private val password: String = "") : ArchiveReader() {
    private var cached: List<ArchiveItem>? = null
    private var copy: JoinCache.Copy? = null
    private var decrypted = false
    private val parts = RarUnlock.volumes(file)
    private var checks: Map<String, RarUnlock.Check> = emptyMap()

    /** Calls [onItem] for each file and folder, in order, until it returns false. Links and the like are left out. */
    private fun walk(onItem: (ArchiveItem, Long) -> Boolean) {
        val info = LongArray(3)
        var handle = 0L
        if (password.isEmpty() && RarUnlock.namesLocked(parts[0])) throw PasswordException(false)
        try {
            handle = RarNative.open((copy?.file ?: parts[0]).absolutePath.toByteArray())
            var index = 0
            while (true) {
                val name = RarNative.next(handle, info) ?: break
                val flags = info[2].toInt()
                if (flags and SPECIAL != 0) continue
                val item = ArchiveItem(
                    index++, String(name, Charsets.UTF_8), flags and FOLDER != 0, info[0], -1L, info[1] * 1000L,
                    encrypted = flags and ENCRYPTED != 0,
                )
                if (!onItem(item, handle)) break
            }
        } catch (e: IOException) {
            // libarchive says "encrypted" or "encryption" when the names themselves are locked.
            if (e !is PasswordException && e.message.orEmpty().contains("encrypt", ignoreCase = true)) throw PasswordException(password.isNotEmpty())
            throw e
        } finally {
            if (handle != 0L) RarNative.close(handle)
        }
    }

    override fun list(): List<ArchiveItem> {
        cached?.let { return it }
        if (parts.size > 1 || RarUnlock.isPart(parts[0]) || (password.isNotEmpty() && RarUnlock.namesLocked(parts[0]))) unlock()
        val out = ArrayList<ArchiveItem>()
        walk { item, _ -> out.add(item) }
        cached = out
        return out
    }

    private fun unlock() {
        if (copy != null) return
        // Decrypting needs the copy and up to two scratch files at once; only joining needs one.
        val space = if (password.isNotEmpty()) 3 else 2
        val made = JoinCache.acquire(file, parts, password, "open.rar", space) { it.info = RarUnlock.unlock(parts, password, it.file) }
        val result = made.info as RarUnlock.Result
        checks = result.checks
        decrypted = result.decrypted
        copy = made
    }

    override fun visit(wanted: Set<Int>?, onItem: (ArchiveItem, () -> InputStream) -> Boolean) {
        val items = list()
        // The names came from the unlocked copy when they were locked, which no longer says what was encrypted.
        val locked = items.any { it.encrypted && (wanted == null || it.index in wanted) }
        // Said before anything is written, so a locked archive is never half extracted.
        if (locked && password.isEmpty()) throw PasswordException(false)
        if (locked) unlock()
        walk { item, handle ->
            if (wanted != null && item.index !in wanted) return@walk true
            onItem(item) {
                val stream = EntryStream(handle)
                if (decrypted) Checked(stream, checks[item.name]) else stream
            }
        }
    }

    override fun close() {
        copy?.let { JoinCache.release(it) }
        copy = null
    }

    /** Turns a read that fails in an unlocked entry into a wrong password, which is what it almost always means. */
    private class Checked(input: InputStream, private val check: RarUnlock.Check?) : FilterInputStream(input) {
        private val crc = CRC32()

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = try {
                `in`.read(b, off, len)
            } catch (e: IOException) {
                throw PasswordException(true).apply { initCause(e) }
            }
            if (n > 0) crc.update(b, off, n)
            if (n < 0 && check != null && !check.matches(crc.value)) throw IOException("The file is damaged: its checksum does not match.")
            return n
        }
    }

    /** What the current entry holds; good until the next entry is read. */
    private class EntryStream(private val handle: Long) : InputStream() {
        private var closed = false

        override fun read(): Int {
            val one = ByteArray(1)
            while (true) {
                val n = read(one, 0, 1)
                if (n < 0) return -1
                if (n > 0) return one[0].toInt() and 0xFF
            }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (closed) throw IOException("Stream closed")
            return RarNative.read(handle, b, off, len)
        }

        override fun close() {
            closed = true
        }
    }

    private companion object {
        const val FOLDER = 1
        const val ENCRYPTED = 2
        const val SPECIAL = 4
    }
}
