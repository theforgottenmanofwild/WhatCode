package com.whatcode.apk

import com.whatcode.files.FileOps
import com.whatcode.files.JobProgress
import net.lingala.zip4j.io.outputstream.SplitOutputStream
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.Zip4jConfig
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.apache.commons.compress.compressors.lz4.BlockLZ4CompressorOutputStream
import org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorOutputStream
import org.tukaani.xz.LZMA2Options
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.Date

/**
 * Makes archives: zip (with ZipCrypto or AES and pieces), 7z, tar and tar squeezed with bzip2, gzip, xz, LZ4 or Zstandard.
 * Symbolic links inside a folder are left out, and the archive is never packed into itself. A job that stops or fails
 * leaves nothing behind.
 */
object ArchiveWriter {

    /** What one archive holds, and the files it was written to (more than one when it was split). */
    class Result(val files: Int, val bytes: Long, val elapsedMs: Long, val outputs: List<File>)

    /** What [createInFolder] did. */
    class Summary(val archives: List<File>, val files: Int, val bytes: Long, val elapsedMs: Long, val sourcesDeleted: Boolean)

    private const val BUFFER = 128 * 1024

    /** Where one file goes into an archive being written. */
    private interface Sink : Closeable {
        fun directory(path: String, time: Long)
        fun beginFile(path: String, time: Long, size: Long, executable: Boolean)
        fun write(buf: ByteArray, off: Int, len: Int)
        fun endFile()

        /** Writes what the end of the archive holds. Not called when the job stopped. */
        fun finish()

        /** After this, [close] only lets go of the file and does not mind what is half written. */
        fun abort()
    }

    /**
     * Makes one archive from [sources] as [options] says, in the file [dest] (its pieces beside it when it is split).
     * [progress] counts the bytes read. When [cancelled] turns true, or something fails, nothing is left behind.
     */
    fun create(
        sources: List<File>,
        dest: File,
        options: ArchiveOptions,
        cancelled: () -> Boolean = { false },
        progress: JobProgress? = null,
        onProgress: (filesAdded: Int, bytesRead: Long) -> Unit = { _, _ -> },
    ): Result {
        val startedAt = System.nanoTime()
        dest.parentFile?.mkdirs()
        var filesAdded = 0
        var bytesRead = 0L
        val buf = ByteArray(BUFFER)
        var completed = false
        val outReal = dest.canonicalFile
        val zipPieces = options.format == ArchiveFormat.ZIP && options.pieceBytes > 0
        val pieceStem = dest.name.removeSuffix(".zip").removeSuffix(".ZIP")
        val keepLinks = arrayOf(LinkOption.NOFOLLOW_LINKS)
        val followLinks = emptyArray<LinkOption>()
        var sink: Sink? = null
        try {
            val s = openSink(dest, options)
            sink = s
            fun isOutput(real: File): Boolean =
                real == outReal || (zipPieces && real.parentFile == outReal.parentFile && PIECE_Z.matches(real.name.removePrefix(pieceStem)))

            fun writeEntry(file: File, real: File, entryPath: String, top: Boolean) {
                if (cancelled()) return
                val attrs = try {
                    Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, *(if (top) followLinks else keepLinks))
                } catch (_: IOException) {
                    return
                }
                if (!top && attrs.isSymbolicLink) return
                if (isOutput(real)) return
                val clean = ArchiveBrowser.cleanEntryPath(entryPath) ?: return
                val time = maxOf(0L, attrs.lastModifiedTime().toMillis())
                if (attrs.isDirectory) {
                    val dirPath = if (clean.endsWith("/")) clean else "$clean/"
                    s.directory(dirPath, time)
                    val kids = file.listFiles() ?: return
                    for (kid in kids) {
                        if (cancelled()) break
                        writeEntry(kid, File(real, kid.name), dirPath + kid.name, top = false)
                    }
                } else if (attrs.isRegularFile) {
                    val size = attrs.size()
                    s.beginFile(clean.trimEnd('/'), time, size, file.canExecute())
                    progress?.current = file.name
                    var written = 0L
                    var stopped = false
                    FileInputStream(file).use { input ->
                        while (true) {
                            if (cancelled()) {
                                stopped = true
                                break
                            }
                            val n = input.read(buf)
                            if (n < 0) break
                            // A file that grew while it was read is cut at the size that was announced (tar needs it exact).
                            val take = if (written + n > size && options.format.isTar) (size - written).toInt() else n
                            if (take > 0) s.write(buf, 0, take)
                            written += take
                            bytesRead += take
                            progress?.add(take.toLong())
                            if (take < n) break
                        }
                    }
                    if (stopped) {
                        s.abort()
                        return
                    }
                    if (options.format.isTar && written < size) throw IOException("${file.name} changed while it was being archived.")
                    s.endFile()
                    filesAdded++
                    onProgress(filesAdded, bytesRead)
                }
            }
            for (src in sources) {
                if (cancelled()) break
                if (!src.exists() && !Files.isSymbolicLink(src.toPath())) continue
                writeEntry(src, src.canonicalFile, src.name, top = true)
            }
            if (cancelled()) {
                s.abort()
            } else {
                s.finish()
            }
            s.close()
            sink = null
            completed = !cancelled()
            if (completed && options.pieceBytes > 0 && options.format != ArchiveFormat.ZIP) {
                splitFile(dest, options.pieceBytes, cancelled)
                completed = !cancelled()
            }
        } finally {
            sink?.let {
                it.abort()
                runCatching { it.close() }
            }
            if (!completed) deleteOutputs(dest, options)
        }
        return Result(filesAdded, bytesRead, (System.nanoTime() - startedAt) / 1_000_000, if (completed) outputsOf(dest, options) else emptyList())
    }

    /**
     * Makes the archive or archives for [sources] in [folder]. With [ArchiveOptions.separate] and more than one source,
     * each one gets an archive named after it; otherwise one archive called [name] holds them all. A name that is taken
     * gets a number. With [ArchiveOptions.deleteSources], the sources are deleted once every archive is whole.
     */
    fun createInFolder(
        sources: List<File>,
        folder: File,
        name: String,
        options: ArchiveOptions,
        cancelled: () -> Boolean = { false },
        progress: JobProgress? = null,
    ): Summary {
        val startedAt = System.nanoTime()
        val split = options.pieceBytes > 0
        fun unique(wanted: String) = ArchiveNames.unique(wanted, options.format, split) { File(folder, it).exists() }
        val jobs: List<Pair<String, List<File>>> =
            if (options.separate && sources.size > 1) {
                sources.map { src ->
                    val stem = if (src.isDirectory) src.name else src.nameWithoutExtension.ifEmpty { src.name }
                    "$stem.${options.format.extension}" to listOf(src)
                }
            } else {
                listOf(name to sources)
            }
        val made = ArrayList<File>()
        var files = 0
        var bytes = 0L
        var failure: Exception? = null
        for ((wanted, group) in jobs) {
            if (cancelled()) break
            val target = File(folder, unique(wanted))
            try {
                val result = create(group, target, options, cancelled, progress)
                if (cancelled()) break
                files += result.files
                bytes += result.bytes
                made.add(target)
            } catch (e: Exception) {
                failure = e
                break
            }
        }
        if (failure != null || cancelled()) {
            // One archive in a separate run may be done and the next not: only a whole job leaves archives behind.
            made.forEach { deleteOutputs(it, options) }
            if (failure != null) throw failure
            return Summary(emptyList(), files, bytes, (System.nanoTime() - startedAt) / 1_000_000, false)
        }
        var deleted = false
        if (options.deleteSources && made.isNotEmpty()) {
            for (src in sources) {
                if (cancelled()) break
                try {
                    FileOps.delete(src, cancelled)
                } catch (_: Exception) {
                    // A source that cannot be deleted stays; the archive is already whole.
                }
            }
            deleted = true
        }
        return Summary(made, files, bytes, (System.nanoTime() - startedAt) / 1_000_000, deleted)
    }

    // ------------------------------------------------------------------ the sinks

    private fun openSink(dest: File, options: ArchiveOptions): Sink = when (options.format) {
        ArchiveFormat.ZIP -> ZipSink(dest, options)
        ArchiveFormat.SEVEN_Z -> SevenZSink(dest, options)
        else -> TarSink(dest, options)
    }

    private class ZipSink(dest: File, private val options: ArchiveOptions) : Sink {
        private val out: ZipOutputStream
        private var aborted = false

        init {
            val raw: OutputStream = if (options.pieceBytes > 0) {
                SplitOutputStream(dest, options.pieceBytes)
            } else {
                BufferedOutputStream(FileOutputStream(dest), 256 * 1024)
            }
            out = ZipOutputStream(raw, if (options.encrypts) options.password.toCharArray() else null, Zip4jConfig(StandardCharsets.UTF_8, BUFFER, true), null)
        }

        private fun parameters(path: String, time: Long): ZipParameters = ZipParameters().apply {
            fileNameInZip = path
            lastModifiedFileTime = time
            if (options.level == ArchiveLevel.STORE) {
                compressionMethod = CompressionMethod.STORE
            } else {
                compressionMethod = CompressionMethod.DEFLATE
                val wanted = ArchiveLevels.deflate(options.level)
                compressionLevel = net.lingala.zip4j.model.enums.CompressionLevel.values().first { it.level == wanted }
            }
        }

        override fun directory(path: String, time: Long) {
            out.putNextEntry(parameters(path, time).apply { entrySize = 0 })
            out.closeEntry()
        }

        override fun beginFile(path: String, time: Long, size: Long, executable: Boolean) {
            val p = parameters(path, time)
            p.entrySize = size
            if (options.encrypts) {
                p.isEncryptFiles = true
                when (options.encryption) {
                    ZipEncryption.ZIP_CRYPTO -> p.encryptionMethod = EncryptionMethod.ZIP_STANDARD
                    ZipEncryption.AES_128 -> setAes(p, AesKeyStrength.KEY_STRENGTH_128)
                    ZipEncryption.AES_256 -> setAes(p, AesKeyStrength.KEY_STRENGTH_256)
                }
            }
            out.putNextEntry(p)
        }

        private fun setAes(p: ZipParameters, strength: AesKeyStrength) {
            p.encryptionMethod = EncryptionMethod.AES
            p.aesKeyStrength = strength
        }

        override fun write(buf: ByteArray, off: Int, len: Int) = out.write(buf, off, len)
        override fun endFile() {
            out.closeEntry()
        }

        override fun finish() = Unit
        override fun abort() {
            aborted = true
        }

        override fun close() {
            try {
                out.close()
            } catch (e: IOException) {
                if (!aborted) throw e
            }
        }
    }

    private class SevenZSink(dest: File, private val options: ArchiveOptions) : Sink {
        private val out = if (options.encrypts) SevenZOutputFile(dest, options.password.toCharArray()) else SevenZOutputFile(dest)
        private val preset = ArchiveLevels.fitLzma(ArchiveLevels.lzmaPreset(options.level), Runtime.getRuntime().maxMemory())
        private var aborted = false

        init {
            // COPY takes no options, and each of the others gets the preset worked out from the level.
            out.setContentMethods(
                listOf(if (options.level == ArchiveLevel.STORE) SevenZMethodConfiguration(SevenZMethod.COPY) else SevenZMethodConfiguration(SevenZMethod.LZMA2, LZMA2Options(preset))),
            )
        }

        private fun entry(path: String, time: Long, dir: Boolean): SevenZArchiveEntry = SevenZArchiveEntry().apply {
            name = path.trimEnd('/')
            isDirectory = dir
            lastModifiedDate = Date(time)
        }

        override fun directory(path: String, time: Long) {
            out.putArchiveEntry(entry(path, time, true))
            out.closeArchiveEntry()
        }

        override fun beginFile(path: String, time: Long, size: Long, executable: Boolean) {
            val e = entry(path, time, false)
            if (options.level != ArchiveLevel.STORE && size > 0) {
                // Each file is its own block, and the encoder reserves memory for its whole window, so a small file
                // gets a small one instead of the big one the level asks for.
                val window = LZMA2Options(preset)
                window.dictSize = size.coerceIn(LZMA2Options.DICT_SIZE_MIN.toLong(), maxOf(window.dictSize, LZMA2Options.DICT_SIZE_MIN).toLong()).toInt()
                e.setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, window)))
            }
            out.putArchiveEntry(e)
        }

        override fun write(buf: ByteArray, off: Int, len: Int) = out.write(buf, off, len)
        override fun endFile() = out.closeArchiveEntry()
        override fun finish() = out.finish()
        override fun abort() {
            aborted = true
        }

        override fun close() {
            try {
                out.close()
            } catch (e: IOException) {
                if (!aborted) throw e
            }
        }
    }

    private class TarSink(dest: File, private val options: ArchiveOptions) : Sink {
        private val tar: TarArchiveOutputStream
        private var aborted = false

        init {
            val raw = BufferedOutputStream(FileOutputStream(dest), 256 * 1024)
            tar = try {
                TarArchiveOutputStream(squeeze(raw, options)).apply {
                    setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                }
            } catch (e: Exception) {
                runCatching { raw.close() }
                throw e
            }
        }

        override fun directory(path: String, time: Long) {
            val e = TarArchiveEntry(path)
            e.modTime = Date(time)
            e.mode = DIR_MODE
            tar.putArchiveEntry(e)
            tar.closeArchiveEntry()
        }

        override fun beginFile(path: String, time: Long, size: Long, executable: Boolean) {
            val e = TarArchiveEntry(path)
            e.size = size
            e.modTime = Date(time)
            e.mode = if (executable) DIR_MODE else FILE_MODE
            tar.putArchiveEntry(e)
        }

        override fun write(buf: ByteArray, off: Int, len: Int) = tar.write(buf, off, len)
        override fun endFile() = tar.closeArchiveEntry()
        override fun finish() = tar.finish()
        override fun abort() {
            aborted = true
        }

        override fun close() {
            try {
                tar.close()
            } catch (e: IOException) {
                if (!aborted) throw e
            }
        }

        private companion object {
            const val DIR_MODE = 493 // 0755
            const val FILE_MODE = 420 // 0644
        }
    }

    /** [raw] with the squeezing of a tar format around it. */
    internal fun squeeze(raw: OutputStream, options: ArchiveOptions): OutputStream = when (options.format) {
        ArchiveFormat.TAR_GZ -> GzipCompressorOutputStream(raw, GzipParameters().apply { compressionLevel = ArchiveLevels.deflate(options.level) })
        ArchiveFormat.TAR_BZ2 -> BZip2CompressorOutputStream(raw, ArchiveLevels.bzip2Block(options.level))
        ArchiveFormat.TAR_XZ -> XZCompressorOutputStream(raw, ArchiveLevels.fitLzma(ArchiveLevels.lzmaPreset(options.level), Runtime.getRuntime().maxMemory()))
        ArchiveFormat.TAR_LZ4 -> {
            val builder = BlockLZ4CompressorOutputStream.createParameterBuilder()
            val lz = if (options.level == ArchiveLevel.STORE || options.level == ArchiveLevel.FASTEST || options.level == ArchiveLevel.FAST) {
                builder.tunedForSpeed().build()
            } else {
                builder.tunedForCompressionRatio().build()
            }
            FramedLZ4CompressorOutputStream(raw, FramedLZ4CompressorOutputStream.Parameters(FramedLZ4CompressorOutputStream.BlockSize.M4, lz))
        }
        ArchiveFormat.TAR_ZSTD -> ZstdCompressorOutputStream(raw, ArchiveLevels.zstd(options.level))
        else -> raw
    }

    // ------------------------------------------------------------------ pieces and clean-up

    private val PIECE_Z = Regex("""\.z\d{2,}""", RegexOption.IGNORE_CASE)

    /** The most pieces the three-digit ending can number. */
    private const val MAX_PIECES = 999

    /**
     * Cuts the archive [file] that is already there into `file.001`, `file.002`... of [pieceBytes] each, and deletes it
     * afterwards only with [deleteOriginal]. Never writes over a file. Returns the pieces, or nothing when it was stopped.
     */
    fun splitArchive(
        file: File,
        pieceBytes: Long,
        deleteOriginal: Boolean,
        cancelled: () -> Boolean = { false },
        progress: JobProgress? = null,
    ): List<File> {
        val folder = file.absoluteFile.parentFile ?: throw IOException("This archive cannot be split here.")
        val name = file.name
        val type = ArchiveNames.detect(name)
        val zipPieces = name.endsWith(".zip", ignoreCase = true) && File(folder, name.dropLast(4) + ".z01").exists()
        val rarParts = type?.kind == ArchiveKind.RAR && (RarUnlock.volumes(file).size > 1 || RarUnlock.isPart(file))
        if (type?.volume == true || zipPieces || rarParts) throw IOException("This archive is already split.")
        val length = file.length()
        if (pieceBytes <= 0 || length <= pieceBytes) throw IOException("This archive already fits in one piece of that size.")
        val count = (length - 1) / pieceBytes + 1
        if (count > MAX_PIECES) throw IOException("That would make more than 999 pieces. Choose a bigger size.")
        if ((1..count.toInt()).any { File(folder, ArchiveNames.piece(name, it)).exists() }) {
            throw IOException("Pieces with this name are already there.")
        }
        if (folder.usableSpace in 1 until length) throw IOException("There is not enough free space to split this archive.")
        return splitFile(File(folder, name), pieceBytes, cancelled, deleteOriginal, progress)
    }

    /**
     * Puts `name.001`, `name.002`... back into one file beside them, starting from [first]. A name that is taken gets a
     * number. The pieces are deleted only with [deletePieces], once the whole file is there. Null when it was stopped.
     */
    fun joinPieces(
        first: File,
        deletePieces: Boolean,
        cancelled: () -> Boolean = { false },
        progress: JobProgress? = null,
    ): File? {
        val folder = first.absoluteFile.parentFile ?: throw IOException("These pieces cannot be joined here.")
        if (!first.name.endsWith(".001") || first.name.length == 4) throw IOException("Start from the .001 piece.")
        val name = first.name.dropLast(4)
        val pieces = ArrayList<File>()
        while (pieces.size < MAX_PIECES) {
            val piece = File(folder, ArchiveNames.piece(name, pieces.size + 1))
            if (!piece.isFile) break
            pieces.add(piece)
        }
        val gap = folder.list().orEmpty().any {
            it.length == name.length + 4 && it.startsWith("$name.") && (it.takeLast(3).toIntOrNull() ?: 0) > pieces.size
        }
        if (pieces.isEmpty() || gap) throw IOException("A piece of this file is missing.")
        val length = pieces.sumOf { it.length() }
        if (folder.usableSpace in 1 until length) throw IOException("There is not enough free space to join these pieces.")

        val dot = name.lastIndexOf('.')
        var target = File(folder, name)
        var n = 2
        while (target.exists()) {
            target = File(folder, if (dot > 0) "${name.substring(0, dot)} ($n)${name.substring(dot)}" else "$name ($n)")
            n++
        }
        val scratch = File.createTempFile("join", ".part", folder)
        try {
            FileOutputStream(scratch).use { out ->
                val buf = ByteArray(BUFFER)
                for (piece in pieces) {
                    FileInputStream(piece).use { input ->
                        while (true) {
                            if (cancelled()) return null
                            val read = input.read(buf)
                            if (read < 0) break
                            out.write(buf, 0, read)
                            progress?.add(read.toLong())
                        }
                    }
                }
            }
            if (cancelled()) return null
            if (!scratch.renameTo(target)) throw IOException("The joined file could not be saved.")
            if (deletePieces) pieces.forEach { it.delete() }
            return target
        } finally {
            scratch.delete()
        }
    }

    /** Cuts [file] into `file.001`, `file.002`... of [volumeBytes] each, then deletes [file] if asked. No piece is left if it stops. */
    private fun splitFile(
        file: File,
        volumeBytes: Long,
        cancelled: () -> Boolean,
        deleteOriginal: Boolean = true,
        progress: JobProgress? = null,
    ): List<File> {
        if (file.length() > 0 && (file.length() - 1) / volumeBytes + 1 > MAX_PIECES) {
            throw IOException("That would make more than 999 pieces. Choose a bigger size.")
        }
        val parts = ArrayList<File>()
        var whole = false
        var done = false
        try {
            FileInputStream(file).use { input ->
                val buf = ByteArray(BUFFER)
                var number = 1
                while (!cancelled()) {
                    val part = File(file.parentFile, ArchiveNames.piece(file.name, number))
                    parts.add(part)
                    var written = 0L
                    BufferedOutputStream(FileOutputStream(part), 256 * 1024).use { out ->
                        while (written < volumeBytes && !cancelled()) {
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), volumeBytes - written).toInt())
                            if (n < 0) break
                            out.write(buf, 0, n)
                            written += n
                            progress?.add(n.toLong())
                        }
                    }
                    if (written == 0L) {
                        part.delete()
                        parts.remove(part)
                        whole = true
                        break
                    }
                    if (written < volumeBytes) {
                        whole = true
                        break
                    }
                    number++
                }
            }
            if (whole && !cancelled()) {
                // Set first: a Cancel from here on must not remove the pieces once the original may be gone.
                done = true
                if (deleteOriginal) file.delete()
                return parts
            }
            return emptyList()
        } finally {
            if (!done) parts.forEach { it.delete() }
        }
    }

    /** The archive [dest] as a person gets it: its first piece and the rest when it was split, or the file itself. */
    private fun outputsOf(dest: File, options: ArchiveOptions): List<File> {
        val folder = dest.parentFile ?: return listOf(dest)
        val all = folder.listFiles() ?: return listOf(dest)
        return when {
            options.pieceBytes <= 0 -> listOf(dest)
            options.format == ArchiveFormat.ZIP -> {
                val stem = dest.name.removeSuffix(".zip").removeSuffix(".ZIP")
                (all.filter { it.name.startsWith(stem) && PIECE_Z.matches(it.name.removePrefix(stem)) }.sortedBy { it.name } + dest).distinct()
            }
            else -> all.filter { it.name.startsWith(dest.name + ".") && Regex("""\d{3}""").matches(it.name.removePrefix(dest.name + ".")) }.sortedBy { it.name }
        }
    }

    /** Deletes the archive [dest] and every piece of it. */
    internal fun deleteOutputs(dest: File, options: ArchiveOptions) {
        val folder = dest.parentFile
        dest.delete()
        // Pieces are only looked for when the archive was to be split, so a file that merely has a similar name is safe.
        if (folder == null || options.pieceBytes <= 0) return
        val all = folder.listFiles() ?: return
        for (f in all) {
            val name = f.name
            val isPiece = if (options.format == ArchiveFormat.ZIP) {
                val stem = dest.name.removeSuffix(".zip").removeSuffix(".ZIP")
                name.startsWith(stem) && PIECE_Z.matches(name.removePrefix(stem))
            } else {
                name.startsWith(dest.name + ".") && Regex("""\d{3}""").matches(name.removePrefix(dest.name + "."))
            }
            if (isPiece) f.delete()
        }
    }
}
