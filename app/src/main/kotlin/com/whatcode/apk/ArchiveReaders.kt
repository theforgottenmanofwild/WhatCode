package com.whatcode.apk

import net.lingala.zip4j.exception.ZipException
import org.apache.commons.compress.MemoryLimitException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.ar.ArArchiveInputStream
import org.apache.commons.compress.archivers.arj.ArjArchiveInputStream
import org.apache.commons.compress.archivers.cpio.CpioArchiveInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorInputStream
import org.apache.commons.compress.compressors.lzma.LZMACompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream
import org.apache.commons.compress.utils.MultiReadOnlySeekableByteChannel
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.Collections
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** The archive needs a password ([wrong] false), or the one given did not open it ([wrong] true). */
class PasswordException(val wrong: Boolean) : IOException(if (wrong) "Wrong password" else "This archive needs a password")

/** One thing in an archive: its path, whether it is a folder, and what is known of its size and date before it is read. */
class ArchiveItem(
    /** Its place in [ArchiveReader.list]; [ArchiveReader.visit] picks things by it. */
    val index: Int,
    val name: String,
    val isDir: Boolean,
    /** The size when unpacked, or -1 when the format does not say. */
    val size: Long,
    /** The size in the archive, or -1 when the format does not say. */
    val packed: Long,
    /** The last change in milliseconds, or 0. */
    val time: Long,
    /** True when reading it takes a password. */
    val encrypted: Boolean = false,
)

/**
 * One way to read an archive. [list] is cheap where the format allows (zip and 7z read their index) and a pass over
 * the whole file for tar. [visit] hands the chosen things over in the order the archive holds them, so the formats that
 * can only be read from the start are not read twice for each thing.
 */
abstract class ArchiveReader : Closeable {
    abstract fun list(): List<ArchiveItem>

    /**
     * Calls [onItem] for each thing whose index is in [wanted] (all of them for null), with a way to open what it holds.
     * The stream is only opened if [onItem] asks for it, and is good only until [onItem] returns. Stops when [onItem]
     * returns false. Throws [PasswordException] when a thing cannot be read without a password or with the one given.
     */
    abstract fun visit(wanted: Set<Int>?, onItem: (ArchiveItem, () -> InputStream) -> Boolean)
}

/** Reads a split archive from a temporary copy with its [pieces] put back together (see [JoinCache]). */
private class JoinedReader(source: File, pieces: List<File>, name: String, password: String?) : ArchiveReader() {
    private val copy = JoinCache.acquire(source, pieces, "", name, 1) { made ->
        made.file.outputStream().use { out ->
            ArchiveReaders.joined(pieces).use { input ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    JoinCache.tick(n.toLong())
                }
            }
        }
    }
    private val inner: ArchiveReader = try {
        ArchiveReaders.open(copy.file, password)
    } catch (e: Throwable) {
        JoinCache.release(copy)
        throw e
    }

    override fun list(): List<ArchiveItem> = inner.list()

    override fun visit(wanted: Set<Int>?, onItem: (ArchiveItem, () -> InputStream) -> Boolean) = inner.visit(wanted, onItem)

    override fun close() {
        try {
            inner.close()
        } finally {
            JoinCache.release(copy)
        }
    }
}

/** Opens the reader that fits an archive's name. */
object ArchiveReaders {

    private val MEMORY_KB: Int get() = (Runtime.getRuntime().maxMemory() / 2048L).coerceIn(16L * 1024L, Int.MAX_VALUE.toLong()).toInt()

    /** Opens [file] with [password] (empty or null for none). Throws [IOException] for what cannot be read. */
    fun open(file: File, password: String? = null): ArchiveReader {
        val type = ArchiveNames.detect(file.name) ?: throw IOException("${file.name} is not an archive this app can read.")
        val pw = password.orEmpty()
        // Pieces of a zip, RAR or single file are joined first: their readers need one file.
        if (type.volume && (type.kind == ArchiveKind.ZIP || type.kind == ArchiveKind.RAR || type.kind == ArchiveKind.SINGLE)) {
            return JoinedReader(file, volumes(file, type), file.name.dropLast(4), password)
        }
        return when (type.kind) {
            ArchiveKind.ZIP -> if (pw.isNotEmpty() || isSplitZip(file)) Zip4jReader(file, pw) else openZip(file)
            ArchiveKind.SEVEN_Z -> SevenZReader(volumes(file, type), pw)
            ArchiveKind.SINGLE -> SingleReader(file, type.packing)
            ArchiveKind.RAR -> RarReader(file, pw)
            ArchiveKind.TAR, ArchiveKind.CPIO, ArchiveKind.AR, ArchiveKind.ARJ -> StreamReader(file, type, volumes(file, type))
        }
    }

    /**
     * A zip with no password typed. The JDK reader is quick and safe for the big ones, but it will not even open a zip
     * with ZipCrypto entries, so for those zip4j lists the names and the contents ask for the password.
     */
    private fun openZip(file: File): ArchiveReader = try {
        JavaZipReader(file)
    } catch (e: java.util.zip.ZipException) {
        if (e.message.orEmpty().contains("encrypted", ignoreCase = true)) Zip4jReader(file, "") else throw e
    }

    private fun isSplitZip(file: File): Boolean {
        val stem = file.name.substring(0, file.name.length - ".zip".length).takeIf { file.name.endsWith(".zip", ignoreCase = true) } ?: return false
        return File(file.parentFile, "$stem.z01").exists()
    }

    /** True when reading [file] may first need a temporary copy of it (see [JoinCache]). */
    fun needsCopy(file: File, password: String?): Boolean {
        val type = ArchiveNames.detect(file.name) ?: return false
        if (type.volume) return type.kind == ArchiveKind.ZIP || type.kind == ArchiveKind.RAR || type.kind == ArchiveKind.SINGLE
        if (type.kind != ArchiveKind.RAR) return false
        return !password.isNullOrEmpty() || runCatching { RarUnlock.volumes(file).size > 1 || RarUnlock.isPart(file) }.getOrDefault(false)
    }

    /** The pieces of a split archive from the first up, or just [file] when it is not one. */
    fun volumes(file: File, type: ArchiveType): List<File> {
        if (!type.volume) return listOf(file)
        val base = file.name.substring(0, file.name.length - 4)
        val out = ArrayList<File>()
        var n = 1
        while (true) {
            val piece = File(file.parentFile, ArchiveNames.piece(base, n))
            if (!piece.isFile) break
            out.add(piece)
            n++
        }
        return out.ifEmpty { listOf(file) }
    }

    /** The bytes of [files] one after the other. */
    fun joined(files: List<File>): InputStream {
        if (files.size == 1) return BufferedInputStream(FileInputStream(files[0]), 128 * 1024)
        val opened = ArrayList<InputStream>()
        try {
            for (f in files) opened.add(FileInputStream(f))
        } catch (e: IOException) {
            opened.forEach { runCatching { it.close() } }
            throw e
        }
        return BufferedInputStream(SequenceInputStream(Collections.enumeration(opened)), 128 * 1024)
    }

    /** [raw] unsqueezed the way [packing] says. */
    fun unpack(packing: Packing, raw: InputStream): InputStream = when (packing) {
        Packing.NONE -> raw
        Packing.GZIP -> GzipCompressorInputStream(raw, true)
        Packing.BZIP2 -> BZip2CompressorInputStream(raw, true)
        Packing.XZ -> XZCompressorInputStream(raw, true, MEMORY_KB)
        Packing.LZMA -> LZMACompressorInputStream(raw, MEMORY_KB)
        Packing.ZSTD -> ZstdCompressorInputStream(raw)
        Packing.LZ4 -> FramedLZ4CompressorInputStream(raw, true)
    }

    internal val memoryLimitKb: Int get() = MEMORY_KB
}

/** Turns what a read throws into [PasswordException] where that is what it means. */
private class Guard(input: InputStream, private val translate: (IOException) -> Exception?) : FilterInputStream(input) {
    override fun read(): Int = try {
        super.read()
    } catch (e: IOException) {
        throw translate(e) ?: e
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int = try {
        `in`.read(b, off, len)
    } catch (e: IOException) {
        throw translate(e) ?: e
    }
}

/** A stream that ignores being closed, for the one stream a tar is read through: the next entry still needs it. */
private class NonClosing(input: InputStream) : FilterInputStream(input) {
    override fun close() = Unit
}

/** Plain zip, apk, jar and aar through the JDK: fast and safe for the big ones. Encrypted zips are for [Zip4jReader]. */
internal class JavaZipReader(file: File) : ArchiveReader() {
    private val zip = ZipFile(file)
    private val entries: List<ZipEntry> = zip.entries().toList()
    private val items: List<ArchiveItem> = entries.mapIndexed { i, e ->
        ArchiveItem(i, e.name, e.isDirectory, e.size, e.compressedSize, e.time, encrypted = e.method == AES_METHOD)
    }

    override fun list(): List<ArchiveItem> = items

    override fun visit(wanted: Set<Int>?, onItem: (ArchiveItem, () -> InputStream) -> Boolean) {
        for (item in items) {
            if (wanted != null && item.index !in wanted) continue
            val entry = entries[item.index]
            val keepOn = onItem(item) {
                if (item.encrypted) throw PasswordException(false)
                try {
                    zip.getInputStream(entry)
                } catch (e: java.util.zip.ZipException) {
                    if (e.message.orEmpty().contains("encrypt", ignoreCase = true)) throw PasswordException(false)
                    throw e
                }
            }
            if (!keepOn) break
        }
    }

    override fun close() = zip.close()

    private companion object {
        const val AES_METHOD = 99
    }
}

/** Zip with a password (ZipCrypto or AES), and zip in pieces (`.z01`), through zip4j. */
internal class Zip4jReader(file: File, private val password: String) : ArchiveReader() {
    private val zip = net.lingala.zip4j.ZipFile(file, password.toCharArray())
    private val headers = zip.fileHeaders
    private val items: List<ArchiveItem> = headers.mapIndexed { i, h ->
        ArchiveItem(i, h.fileName, h.isDirectory, h.uncompressedSize, h.compressedSize, h.lastModifiedTimeEpoch, h.isEncrypted)
    }

    override fun list(): List<ArchiveItem> = items

    override fun visit(wanted: Set<Int>?, onItem: (ArchiveItem, () -> InputStream) -> Boolean) {
        for (item in items) {
            if (wanted != null && item.index !in wanted) continue
            val keepOn = onItem(item) {
                if (item.encrypted && password.isEmpty()) throw PasswordException(false)
                val stream = try {
                    zip.getInputStream(headers[item.index])
                } catch (e: ZipException) {
                    throw badPassword(e, item) ?: e
                }
                Guard(stream) { e -> if (e is ZipException) badPassword(e, item) else null }
            }
            if (!keepOn) break
        }
    }

    private fun badPassword(e: ZipException, item: ArchiveItem): PasswordException? =
        if (item.encrypted && (e.type == ZipException.Type.WRONG_PASSWORD || e.type == ZipException.Type.CHECKSUM_MISMATCH)) PasswordException(true) else null

    override fun close() = Unit
}

/** 7z, from one file or from its pieces (`.7z.001`...). */
internal class SevenZReader(volumes: List<File>, private val password: String) : ArchiveReader() {
    private val sz: SevenZFile
    private val entries: List<SevenZArchiveEntry>
    private val items: List<ArchiveItem>

    init {
        val builder = SevenZFile.builder()
            .setSeekableByteChannel(MultiReadOnlySeekableByteChannel.forFiles(*volumes.toTypedArray()))
            .setMaxMemoryLimitKb(ArchiveReaders.memoryLimitKb)
        if (password.isNotEmpty()) builder.setPassword(password.toCharArray())
        sz = try {
            builder.get()
        } catch (e: PasswordRequiredException) {
            throw PasswordException(false)
        } catch (e: MemoryLimitException) {
            throw e
        } catch (e: IOException) {
            // With a password, a header that does not make sense is most likely one that was opened with the wrong one.
            if (password.isNotEmpty()) throw PasswordException(true) else throw e
        }
        entries = sz.entries.toList()
        items = entries.mapIndexed { i, e ->
            ArchiveItem(
                i, e.name.orEmpty(), e.isDirectory, e.size, -1L,
                if (e.hasLastModifiedDate) e.lastModifiedDate.time else 0L,
                encrypted = e.contentMethods?.any { it.method == SevenZMethod.AES256SHA256 } == true,
            )
        }
    }

    override fun list(): List<ArchiveItem> = items

    override fun visit(wanted: Set<Int>?, onItem: (ArchiveItem, () -> InputStream) -> Boolean) {
        var i = 0
        while (true) {
            // Moving to an entry sets up its decoders, which is where a missing password can show first, and where the
            // entry learns how it was packed: the list alone cannot say which of them are encrypted.
            val entry = try {
                sz.nextEntry ?: break
            } catch (e: PasswordRequiredException) {
                throw PasswordException(false)
            }
            val listed = items[i++]
            val locked = entry.contentMethods?.any { it.method == SevenZMethod.AES256SHA256 } == true
            val item = if (locked && !listed.encrypted) ArchiveItem(listed.index, listed.name, listed.isDir, listed.size, listed.packed, listed.time, encrypted = true) else listed
            if (wanted != null && item.index !in wanted) continue
            val body = object : InputStream() {
                override fun read(): Int = sz.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = sz.read(b, off, len)
            }
            val keepOn = onItem(item) {
                Guard(body) { e ->
                    when {
                        e is PasswordRequiredException -> PasswordException(false)
                        e is MemoryLimitException -> null
                        item.encrypted -> PasswordException(password.isNotEmpty())
                        else -> null
                    }
                }
            }
            if (!keepOn) break
        }
    }

    override fun close() = sz.close()
}

/** tar (in any squeezing, or in pieces), cpio, ar and arj: formats that are only read from the start. */
internal class StreamReader(private val file: File, private val type: ArchiveType, private val volumes: List<File>) : ArchiveReader() {
    private var cached: List<ArchiveItem>? = null

    private fun open(): ArchiveInputStream<out ArchiveEntry> {
        val raw = ArchiveReaders.unpack(if (type.kind == ArchiveKind.TAR) type.packing else Packing.NONE, ArchiveReaders.joined(volumes))
        return when (type.kind) {
            ArchiveKind.TAR -> TarArchiveInputStream(raw)
            ArchiveKind.CPIO -> CpioArchiveInputStream(raw)
            ArchiveKind.AR -> ArArchiveInputStream(raw)
            else -> ArjArchiveInputStream(raw)
        }
    }

    /** Links, devices and the like are left out: a link in an archive could point out of the folder it is extracted to. */
    private fun keep(e: ArchiveEntry): Boolean = when (e) {
        is TarArchiveEntry -> !e.isSymbolicLink && !e.isLink && (e.isFile || e.isDirectory)
        else -> true
    }

    override fun list(): List<ArchiveItem> {
        cached?.let { return it }
        val out = ArrayList<ArchiveItem>()
        open().use { stream ->
            while (true) {
                @Suppress("DEPRECATION")
                val e = stream.nextEntry ?: break
                if (!keep(e)) continue
                out.add(ArchiveItem(out.size, e.name, e.isDirectory, e.size, -1L, e.lastModifiedDate?.time ?: 0L))
            }
        }
        cached = out
        return out
    }

    override fun visit(wanted: Set<Int>?, onItem: (ArchiveItem, () -> InputStream) -> Boolean) {
        val items = list()
        open().use { stream ->
            var i = 0
            while (true) {
                @Suppress("DEPRECATION")
                val e = stream.nextEntry ?: break
                if (!keep(e)) continue
                val item = items.getOrNull(i++) ?: break
                if (wanted != null && item.index !in wanted) continue
                if (!onItem(item) { NonClosing(stream) }) break
            }
        }
    }

    override fun close() = Unit
}

/** A single squeezed file (`.gz`, `.bz2`, `.xz`, `.lzma`, `.zst`, `.lz4`): an archive of one thing. */
internal class SingleReader(private val file: File, private val packing: Packing) : ArchiveReader() {
    private val items = listOf(
        ArchiveItem(0, file.name.substringBeforeLast('.').ifEmpty { file.name }, false, -1L, file.length(), file.lastModified()),
    )

    override fun list(): List<ArchiveItem> = items

    override fun visit(wanted: Set<Int>?, onItem: (ArchiveItem, () -> InputStream) -> Boolean) {
        if (wanted != null && 0 !in wanted) return
        var stream: InputStream? = null
        try {
            onItem(items[0]) {
                ArchiveReaders.unpack(packing, BufferedInputStream(FileInputStream(file), 128 * 1024)).also { stream = it }
            }
        } finally {
            stream?.let { runCatching { it.close() } }
        }
    }

    override fun close() = Unit
}
