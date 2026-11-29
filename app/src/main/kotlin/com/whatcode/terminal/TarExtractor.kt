package com.whatcode.terminal

import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.zip.GZIPInputStream

/**
 * Minimal POSIX ustar / PAX `.tar.gz` extractor for unpacking Alpine minirootfs without shelling out to `tar`.
 * Supports regular files, directories, symlinks, hardlinks, and PAX `path` / `linkpath` extended headers.
 */
object TarExtractor {

    private const val BLOCK = 512

    /** What a corrupt archive is reported as. */
    const val DAMAGED = "The Alpine Linux download is damaged. Try again."

    fun interface Linker {
        fun symlink(target: String, linkPath: String)
    }

    fun interface Chmod {
        fun chmod(path: String, mode: Int)
    }

    fun extractTarGz(
        input: InputStream,
        destDir: File,
        linker: Linker = defaultLinker(),
        chmod: Chmod = defaultChmod(),
        onProgress: ((Long) -> Unit)? = null,
    ) {
        GZIPInputStream(BufferedInputStream(input, 32 * 1024)).use { gz ->
            extractTar(gz, destDir, linker, chmod, onProgress)
        }
    }

    fun extractTar(
        input: InputStream,
        destDir: File,
        linker: Linker = defaultLinker(),
        chmod: Chmod = defaultChmod(),
        onProgress: ((Long) -> Unit)? = null,
    ) {
        destDir.mkdirs()
        val destCanon = destDir.canonicalPath
        val header = ByteArray(BLOCK)
        var paxPath: String? = null
        var paxLink: String? = null
        var totalBytes = 0L

        while (readExact(input, header)) {
            if (header.all { it == 0.toByte() }) break
            // A damaged or mixed-up download shows up here first; stop with a clear message instead of writing
            // files with garbled names.
            if (!checksumOk(header)) throw IOException(DAMAGED)
            val rawName = readString(header, 0, 100)
            val prefix = readString(header, 345, 155)
            val defaultName = if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            val mode = readOctal(header, 100, 8).toInt()
            val size = readOctal(header, 124, 12)
            val type = header[156].toInt().toChar()
            val rawLink = readString(header, 157, 100)

            if (type == 'x' || type == 'g') {
                val data = readBytes(input, size)
                skipPadding(input, size)
                if (type == 'x') {
                    val attrs = parsePax(data)
                    paxPath = attrs["path"]
                    paxLink = attrs["linkpath"]
                }
                continue
            }

            val name = (paxPath ?: defaultName).trimStart('/')
            val linkTarget = paxLink ?: rawLink
            paxPath = null
            paxLink = null

            if (name.isEmpty() || name == ".") {
                skipData(input, size)
                continue
            }

            val out = File(destDir, name)
            val outCanon = out.canonicalPath
            if (outCanon != destCanon && !outCanon.startsWith(destCanon + File.separator)) {
                skipData(input, size)
                continue
            }

            when (type) {
                '5' -> {
                    if (isLinkOrFile(out)) deleteTree(out)
                    out.mkdirs()
                    skipData(input, size)
                    if (mode > 0) runCatching { chmod.chmod(out.absolutePath, mode and 0x1FF) }
                }
                '2' -> {
                    out.parentFile?.mkdirs()
                    deleteTree(out)
                    skipData(input, size)
                    runCatching { linker.symlink(linkTarget, out.absolutePath) }
                }
                '1' -> {
                    out.parentFile?.mkdirs()
                    skipData(input, size)
                    val target = File(destDir, linkTarget.trimStart('/'))
                    if (target.isFile && target.canonicalPath.startsWith(destCanon + File.separator)) {
                        deleteTree(out)
                        target.copyTo(out, overwrite = true)
                        if (mode > 0) runCatching { chmod.chmod(out.absolutePath, mode and 0x1FF) }
                    }
                }
                '0', '\u0000', '7' -> {
                    out.parentFile?.mkdirs()
                    // A later entry for the same name wins, whatever was there before (a folder or a link).
                    if (out.isDirectory || isLink(out)) deleteTree(out)
                    FileOutputStream(out).use { fos ->
                        copyFixed(input, fos, size)
                    }
                    skipPadding(input, size)
                    if (mode > 0) runCatching { chmod.chmod(out.absolutePath, mode and 0x1FF) }
                    totalBytes += size
                    onProgress?.invoke(totalBytes)
                }
                else -> skipData(input, size)
            }
        }
    }

    /**
     * Deletes [file] and, for a real folder, everything in it, without following links: a link is removed itself,
     * never what it points at. Returns quietly when nothing is there.
     */
    fun deleteTree(file: File) {
        val path = file.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            Files.newDirectoryStream(path).use { children -> children.forEach { deleteTree(it.toFile()) } }
        }
        Files.deleteIfExists(path)
    }

    private fun isLink(file: File): Boolean = Files.isSymbolicLink(file.toPath())

    private fun isLinkOrFile(file: File): Boolean {
        val path = file.toPath()
        return Files.isSymbolicLink(path) || Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
    }

    /**
     * The header's own checksum: the sum of its bytes with the checksum field counted as spaces. Old writers summed
     * signed bytes, so either sum is accepted.
     */
    internal fun checksumOk(header: ByteArray): Boolean {
        val stored = readOctal(header, 148, 8)
        var unsigned = 0L
        var signed = 0L
        for (i in header.indices) {
            val b = if (i in 148 until 156) ' '.code.toByte() else header[i]
            unsigned += b.toInt() and 0xFF
            signed += b.toInt()
        }
        return stored == unsigned || stored == signed
    }

    private fun parsePax(data: ByteArray): Map<String, String> {
        val text = data.toString(Charsets.UTF_8)
        val out = HashMap<String, String>()
        var i = 0
        while (i < text.length) {
            val sp = text.indexOf(' ', i)
            if (sp <= i) break
            val len = text.substring(i, sp).toIntOrNull() ?: break
            if (len <= 0 || i + len > text.length) break
            val record = text.substring(sp + 1, i + len).trimEnd('\n')
            val eq = record.indexOf('=')
            if (eq > 0) out[record.substring(0, eq)] = record.substring(eq + 1)
            i += len
        }
        return out
    }

    private fun readExact(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) return if (off == 0) false else throw IOException(DAMAGED)
            off += n
        }
        return true
    }

    private fun readBytes(input: InputStream, size: Long): ByteArray {
        val len = size.toInt()
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = input.read(buf, off, len - off)
            if (n < 0) throw IOException("Truncated tar entry")
            off += n
        }
        return buf
    }

    private fun copyFixed(input: InputStream, out: FileOutputStream, size: Long) {
        val buf = ByteArray(16 * 1024)
        var left = size
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("Truncated tar data")
            out.write(buf, 0, n)
            left -= n
        }
    }

    private fun skipData(input: InputStream, size: Long) {
        if (size <= 0) return
        skipBytes(input, size)
        skipPadding(input, size)
    }

    private fun skipPadding(input: InputStream, size: Long) {
        val rem = (size % BLOCK).toInt()
        if (rem != 0) skipBytes(input, (BLOCK - rem).toLong())
    }

    private fun skipBytes(input: InputStream, count: Long) {
        var left = count
        val buf = ByteArray(4096)
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            left -= n
        }
    }

    private fun readString(buf: ByteArray, offset: Int, len: Int): String {
        var end = offset
        val limit = offset + len
        while (end < limit && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8)
    }

    private fun readOctal(buf: ByteArray, offset: Int, len: Int): Long {
        val s = readString(buf, offset, len).trim()
        if (s.isEmpty()) return 0L
        return s.toLongOrNull(8) ?: 0L
    }

    private fun defaultLinker(): Linker = Linker { target, linkPath ->
        try {
            val osClass = Class.forName("android.system.Os")
            osClass.getMethod("symlink", String::class.java, String::class.java).invoke(null, target, linkPath)
        } catch (_: Throwable) {
            // Best-effort on non-Android JVM unit tests if java.nio.file.Files is available
            runCatching {
                java.nio.file.Files.createSymbolicLink(
                    java.nio.file.Paths.get(linkPath),
                    java.nio.file.Paths.get(target),
                )
            }
        }
    }

    private fun defaultChmod(): Chmod = Chmod { path, mode ->
        try {
            val osClass = Class.forName("android.system.Os")
            osClass.getMethod("chmod", String::class.java, Int::class.javaPrimitiveType).invoke(null, path, mode)
        } catch (_: Throwable) {
            val f = File(path)
            if ((mode and 0b001_000_000) != 0) f.setExecutable(true, false)
        }
    }
}
