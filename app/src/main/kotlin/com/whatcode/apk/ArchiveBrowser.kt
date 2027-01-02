package com.whatcode.apk

import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.files.JobProgress
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale

/**
 * Pure JVM archive inspection and safe extraction for `.apk`, `.zip`, `.jar`, `.aar`, `.7z`, tar in all
 * its squeezings, single squeezed files, cpio, ar and arj (see [ArchiveReaders]), and the entry point for making a zip.
 * Blocks zip-slip path escapes and protects against zip bombs using both declared limits and byte-counted streaming
 * checks.
 */
object ArchiveBrowser {

    /** The bytes the archive takes: all the pieces or parts of a split one, which is read as one. */
    private fun sizeOnDisk(archive: File): Long {
        val type = ArchiveNames.detect(archive.name)
        return when {
            type?.volume == true -> ArchiveReaders.volumes(archive, type).sumOf { it.length() }
            type?.kind == ArchiveKind.RAR -> RarUnlock.volumes(archive).sumOf { it.length() }
            else -> archive.length()
        }
    }

    /**
     * What makes an archive too dangerous to open. A real zip bomb squeezes a huge amount into a tiny file, so the
     * main test is the ratio: once an archive (or one file in it) comes to more than [ratioFloorBytes], it must not
     * be more than [maxRatio] times its packed size. The two caps are for people who want a fixed ceiling; 0 means no
     * cap, which is the default, so a big project with thousands of files opens normally.
     */
    data class BombLimits(
        val maxTotalBytes: Long = DEFAULT_MAX_BYTES,
        val maxEntries: Int = DEFAULT_MAX_ENTRIES,
        val maxRatio: Long = DEFAULT_MAX_RATIO,
        val ratioFloorBytes: Long = DEFAULT_RATIO_FLOOR_BYTES,
    )

    /**
     * What an extraction did. [error] is set when it stopped half way (the files already done stay); [cancelled] when
     * the person stopped it.
     */
    class ExtractSummary(
        val filesExtracted: Int,
        val bytesExtracted: Long,
        val skipped: Int,
        val error: String? = null,
        val cancelled: Boolean = false,
        /** Entries left out because their path would have led outside the folder (zip-slip). */
        val blocked: Int = 0,
        /** How long the work took, in milliseconds, not counting time spent waiting for an answer in the Overwrite box. 0 if not measured. */
        val elapsedMs: Long = 0,
    )

    /** Refused by the ratio test only, so the person may choose to extract it all the same. */
    class BombException(message: String) : SecurityException(message)

    enum class ClashMode { OVERWRITE, SKIP, KEEP_BOTH }

    /** What to do with a file that is already there, as answered in the Overwrite box. */
    enum class ClashAction { REPLACE, SKIP, RENAME, CANCEL }

    /** The file in the archive ([newSize], [newTime]) against the one already in the folder ([oldSize], [oldTime]). */
    class ClashQuery(val path: String, val newSize: Long, val newTime: Long, val oldSize: Long, val oldTime: Long)

    /** The answer; [applyToAll] keeps it for every later file that is already there. */
    class ClashAnswer(val action: ClashAction, val applyToAll: Boolean = false)

    fun isArchive(name: String): Boolean = ArchiveNames.isArchive(name)

    /**
     * Lists direct child entries inside [archiveFile] under [subFolder] (`""` for archive root), formatted as
     * [ExplorerSort.Entry] items so the explorer can reuse its sorting and layouts directly. Throws
     * [PasswordException] when the archive's list is itself locked (a 7z with its names encrypted).
     */
    fun listFolder(archiveFile: File, subFolder: String, password: String? = null): List<ExplorerSort.Entry> {
        val prefix = normalizeFolder(subFolder)
        val dirs = LinkedHashMap<String, ExplorerSort.Entry>()
        val files = ArrayList<ExplorerSort.Entry>()

        ArchiveReaders.open(archiveFile, password).use { reader ->
            for (item in reader.list()) {
                val clean = cleanEntryPath(item.name) ?: continue
                if (prefix.isNotEmpty() && !clean.startsWith(prefix)) continue
                val rest = clean.substring(prefix.length)
                if (rest.isEmpty()) continue
                val slash = rest.indexOf('/')
                if (slash >= 0 || item.isDir) {
                    val dirName = if (slash >= 0) rest.substring(0, slash) else rest
                    if (dirName.isNotEmpty()) {
                        val full = prefix + dirName + "/"
                        if (!dirs.containsKey(full)) {
                            dirs[full] = ExplorerSort.Entry(
                                name = dirName,
                                path = full,
                                isDir = true,
                                size = 0L,
                                modified = maxOf(0L, item.time),
                                count = -1,
                            )
                        }
                    }
                } else {
                    files.add(
                        ExplorerSort.Entry(
                            name = rest,
                            path = clean,
                            isDir = false,
                            size = maxOf(0L, item.size),
                            modified = maxOf(0L, item.time),
                            count = -1,
                        )
                    )
                }
            }
        }
        return dirs.values + files
    }

    /** Reads one entry's bytes from [archiveFile], aborting if its decompressed size exceeds [maxBytes]. */
    fun readEntryBytes(archiveFile: File, entryPath: String, maxBytes: Long = DEFAULT_MAX_ENTRY_READ_BYTES, password: String? = null): ByteArray {
        val target = cleanEntryPath(entryPath)?.trimEnd('/') ?: throw IllegalArgumentException("Invalid archive path")
        ArchiveReaders.open(archiveFile, password).use { reader ->
            val all = reader.list()
            val item = all.firstOrNull { cleanEntryPath(it.name)?.trimEnd('/') == target }
                ?: all.firstOrNull { it.name == entryPath }
                ?: throw IllegalArgumentException("Entry not found: $entryPath")
            if (item.size > maxBytes) throw SecurityException("Entry exceeds the ${maxBytes / (1024 * 1024)} MB limit")
            var bytes: ByteArray? = null
            reader.visit(setOf(item.index)) { _, open ->
                bytes = readCapped(open(), maxBytes, item.size)
                false
            }
            return bytes ?: throw IllegalArgumentException("Entry not found: $entryPath")
        }
    }

    private fun readCapped(stream: InputStream, maxBytes: Long, declared: Long): ByteArray {
        val out = ByteArrayOutputStream(declared.coerceIn(256L, 64 * 1024L).toInt())
        val buf = ByteArray(16 * 1024)
        var total = 0L
        stream.use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw SecurityException("Archive entry exceeds safe decompression limit")
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    /** Resolves [entryPath] under [destDir] and throws [SecurityException] if it would escape [destDir] (zip-slip). */
    fun safeTarget(destDir: File, entryPath: String): File {
        val destCanonical = destDir.canonicalFile
        val out = File(destCanonical, entryPath).canonicalFile
        val destPath = destCanonical.toPath()
        val outPath = out.toPath()
        if (!outPath.startsWith(destPath) || outPath == destPath) {
            throw SecurityException("Blocked zip-slip entry: $entryPath")
        }
        return out
    }

    /** Like [safeTarget] but only by the text of the path, so it asks the disk nothing and is fast for every entry. */
    private fun lexicalTarget(destPath: Path, entryPath: String): File? {
        val out = try {
            destPath.resolve(entryPath).normalize()
        } catch (_: InvalidPathException) {
            return null
        }
        if (!out.startsWith(destPath) || out == destPath) return null
        return out.toFile()
    }

    /**
     * Extracts either a single file/folder prefix ([onlySubPath]) or the whole archive into [destDir]. Enforces zip-slip
     * safety and the [limits] (see [BombLimits]), and checks there is room on the disk before it starts. When a file is
     * already there, [onClash] is asked (and may answer for all the rest), or without it [clashMode] decides. [progress]
     * counts the bytes written and names the file it is at. An entry whose path would lead outside [destDir] is left
     * out and counted in [ExtractSummary.blocked], and the rest is extracted. A new file is written straight into place
     * and deleted again if the job stops or fails; a file that replaces another is written under a temporary name and
     * renamed when it is whole, so a stop or a failure never leaves half a file, nor damages one that was
     * being replaced. A failure while writing stops it and is returned in the summary, with what was already
     * extracted left in place. When something in the archive needs a [password] that was not given or was wrong,
     * [onPassword] is asked for another (null gives up) and the extraction goes on from that file; without it, or when it
     * gives up, [PasswordException] is thrown and nothing of that file is left behind.
     */
    fun extract(
        archiveFile: File,
        destDir: File,
        onlySubPath: String? = null,
        clashMode: ClashMode = ClashMode.KEEP_BOTH,
        limits: BombLimits = BombLimits(),
        cancelled: () -> Boolean = { false },
        onClash: ((ClashQuery) -> ClashAnswer)? = null,
        progress: JobProgress? = null,
        password: String? = null,
        onPassword: ((wrong: Boolean) -> String?)? = null,
    ): ExtractSummary {
        val startedAt = System.nanoTime()
        var waitedNs = 0L
        val destExisted = destDir.isDirectory
        destDir.mkdirs()
        val destPath = destDir.canonicalFile.toPath()
        val destStr = destPath.toString()
        val sub = onlySubPath?.let(::cleanEntryPath)
        var filesOut = 0
        var totalBytes = 0L
        var skipped = 0
        var blocked = 0
        var error: String? = null
        var stopped = false
        // What was already dealt with (extracted or skipped), so that a new try with another password does not ask again.
        val doneRel = HashSet<String>()
        var sticky: ClashAction? = null
        var pw = password

        while (true) {
        try {
        blocked = 0
        ArchiveReaders.open(archiveFile, pw).use { reader ->
            val selected = LinkedHashMap<Int, String>()
            var declaredSum = 0L
            var entriesSeen = 0
            for (entry in reader.list()) {
                if (cancelled()) return ExtractSummary(0, 0, 0, cancelled = true)
                if (entry.name.trim('/', '\\').isEmpty()) continue
                val clean = cleanEntryPath(entry.name)
                if (clean == null) {
                    blocked++
                    continue
                }
                val relPath = when {
                    sub == null -> clean
                    clean == sub.trimEnd('/') -> File(clean).name
                    clean.startsWith(sub.trimEnd('/') + "/") -> clean.substring(sub.trimEnd('/').length + 1)
                    else -> continue
                }
                if (relPath.isEmpty()) continue
                if (lexicalTarget(destPath, relPath) == null) {
                    blocked++
                    continue
                }
                entriesSeen++
                if (limits.maxEntries > 0 && entriesSeen > limits.maxEntries) {
                    throw SecurityException("Archive has more than ${limits.maxEntries} entries (limit set in Settings)")
                }
                if (entry.size > 0) {
                    declaredSum += entry.size
                    if (limits.maxTotalBytes > 0 && declaredSum > limits.maxTotalBytes) {
                        throw SecurityException("Archive is bigger than the size limit set in Settings")
                    }
                }
                selected[entry.index] = relPath
            }
            val packed = sizeOnDisk(archiveFile)
            if (declaredSum > limits.ratioFloorBytes && packed > 0 && declaredSum / packed > limits.maxRatio) {
                throw BombException("Archive unpacks to ${declaredSum / packed} times its size (possible zip bomb)")
            }
            val free = destDir.usableSpace
            if (declaredSum > 0 && free > 0 && declaredSum + SPACE_MARGIN > free) {
                throw IOException(
                    "Not enough free space: needs ${ExplorerSort.sizeLabel(declaredSum, decimal = false)}, " +
                        "has ${ExplorerSort.sizeLabel(free, decimal = false)}",
                )
            }
            progress?.begin(JobProgress.Unit.BYTES, declaredSum)

            val checkedDirs = HashSet<String>()
            // Folders this run made itself: nothing can be in them yet, so a file going in needs no look at the disk.
            val freshDirs = HashSet<String>().also { if (!destExisted) it.add(destStr) }
            // Names already written into those folders (lower case, as shared storage ignores case), to catch a twin.
            val written = HashSet<String>()
            fun ensureDir(dir: File) {
                if (!checkedDirs.add(dir.path)) return
                if (!dir.isDirectory) {
                    val parent = dir.parentFile
                    if (parent != null && dir.path != destStr && parent.path.startsWith(destStr)) ensureDir(parent)
                    if (!dir.mkdir() && !dir.isDirectory) throw IOException("Couldn't create folder ${dir.name}")
                    freshDirs.add(dir.path)
                }
                // A link inside the folder must not lead out of it, so each new folder is looked at once for real.
                if (!dir.canonicalFile.toPath().startsWith(destPath)) throw SecurityException("Blocked unsafe folder: ${dir.name}")
            }

            val buf = ByteArray(128 * 1024)
            val archiveBytes = sizeOnDisk(archiveFile)
            reader.visit(selected.keys) { entry, open ->
                if (cancelled()) {
                    stopped = true
                    return@visit false
                }
                val relPath = selected.getValue(entry.index)
                val rawOut = lexicalTarget(destPath, relPath)!!
                if (entry.isDir) {
                    ensureDir(rawOut)
                    return@visit true
                }
                if (relPath in doneRel) return@visit true
                val parent = rawOut.parentFile ?: destDir
                ensureDir(parent)
                progress?.current = relPath
                var target: File? = rawOut
                var replacing = false
                // In a folder made by this run nothing can be there yet, so the disk isn't asked (a repeated name is).
                val untouched = parent.path in freshDirs && written.add(relPath.lowercase(Locale.ROOT))
                if (!untouched && (rawOut.exists() || Files.isSymbolicLink(rawOut.toPath()))) {
                    val action = when {
                        rawOut.isDirectory -> ClashAction.SKIP
                        sticky != null -> sticky!!
                        onClash != null -> {
                            val asked = System.nanoTime()
                            val answer = onClash(ClashQuery(relPath, entry.size, entry.time, rawOut.length(), rawOut.lastModified()))
                            waitedNs += System.nanoTime() - asked
                            if (answer.applyToAll) sticky = answer.action
                            answer.action
                        }
                        else -> when (clashMode) {
                            ClashMode.OVERWRITE -> ClashAction.REPLACE
                            ClashMode.SKIP -> ClashAction.SKIP
                            ClashMode.KEEP_BOTH -> ClashAction.RENAME
                        }
                    }
                    when (action) {
                        ClashAction.CANCEL -> {
                            stopped = true
                            return@visit false
                        }
                        ClashAction.SKIP -> target = null
                        ClashAction.RENAME -> target = uniqueName(rawOut)
                        ClashAction.REPLACE -> {
                            replacing = true
                            if (Files.isSymbolicLink(rawOut.toPath())) rawOut.delete()
                        }
                    }
                }
                if (target == null) {
                    doneRel.add(relPath)
                    skipped++
                    progress?.add(maxOf(0L, entry.size))
                    return@visit true
                }
                var entryBytes = 0L
                // A new file is written where it belongs and removed again if the job stops or fails. Only a file that
                // replaces another goes under a short hidden name and is renamed once whole, so the old one is never
                // damaged. (A rename per file is slow on shared storage, so it is not paid for new files.)
                val partial = if (replacing) File(target.parentFile ?: destDir, ".wc${System.nanoTime()}.part") else target
                try {
                    open().use { input ->
                        FileOutputStream(partial).use { output ->
                            while (true) {
                                if (cancelled()) {
                                    stopped = true
                                    break
                                }
                                val n = input.read(buf)
                                if (n < 0) break
                                totalBytes += n
                                entryBytes += n
                                if (limits.maxTotalBytes > 0 && totalBytes > limits.maxTotalBytes) {
                                    throw SecurityException("Extracted size passed the size limit set in Settings")
                                }
                                val packedEntry = entry.packed
                                if (packedEntry > 0 && entryBytes > limits.ratioFloorBytes && entryBytes / packedEntry > limits.maxRatio) {
                                    throw BombException("A file unpacks to far more than it should (possible zip bomb)")
                                }
                                // Formats that do not say each file's packed size are held to the size of the whole archive.
                                if (archiveBytes > 0 && totalBytes > limits.ratioFloorBytes && totalBytes / archiveBytes > limits.maxRatio) {
                                    throw BombException("Archive unpacks to far more than its size (possible zip bomb)")
                                }
                                output.write(buf, 0, n)
                                progress?.add(n.toLong())
                            }
                        }
                    }
                    if (!stopped) {
                        if (entry.time > 0) partial.setLastModified(entry.time)
                        if (replacing) {
                            try {
                                Files.move(partial.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                            } catch (_: IOException) {
                                Files.move(partial.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                            }
                        }
                    }
                } catch (e: SecurityException) {
                    partial.delete()
                    throw e
                } catch (e: PasswordException) {
                    partial.delete()
                    throw e
                } catch (e: Exception) {
                    partial.delete()
                    error = "${relPath.substringAfterLast('/')}: ${e.message ?: e.javaClass.simpleName}"
                    return@visit false
                }
                if (stopped) {
                    partial.delete()
                    return@visit false
                }
                filesOut++
                doneRel.add(relPath)
                true
            }
        }
        } catch (e: PasswordException) {
            // Asked for here, so the person can type it while the files before this one stay where they are.
            pw = onPassword?.invoke(e.wrong) ?: throw e
            continue
        } catch (e: Exception) {
            // A refused archive must not leave an empty folder behind. delete() keeps one that has something in it.
            if (!destExisted) destDir.delete()
            throw e
        }
        break
        }
        return ExtractSummary(filesOut, totalBytes, skipped, error, stopped, blocked, (System.nanoTime() - startedAt - waitedNs) / 1_000_000)
    }

    /**
     * Compresses [sources] into the zip [destZip] at the usual level, never following symbolic links inside folders.
     * Cleans up partial output if cancelled or on error. For the other formats, levels, passwords and pieces see
     * [ArchiveWriter].
     */
    fun compress(
        sources: List<File>,
        destZip: File,
        cancelled: () -> Boolean = { false },
        onProgress: (filesAdded: Int, bytesWritten: Long) -> Unit = { _, _ -> },
        progress: JobProgress? = null,
    ): ExtractSummary {
        val result = ArchiveWriter.create(sources, destZip, ArchiveOptions(ArchiveFormat.ZIP, ArchiveLevel.NORMAL), cancelled, progress, onProgress)
        return ExtractSummary(result.files, result.bytes, 0, elapsedMs = result.elapsedMs)
    }

    private fun uniqueName(file: File): File {
        val dir = file.parentFile ?: return file
        val name = file.name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        while (true) {
            val candidate = File(dir, "$stem ($n)$ext")
            if (!candidate.exists()) return candidate
            n++
        }
    }

    private fun normalizeFolder(sub: String): String {
        val clean = sub.replace('\\', '/').trim('/')
        return if (clean.isEmpty()) "" else "$clean/"
    }

    /** Rejects `..` path traversal or rooted entry paths cleanly; normalizes forward slashes. */
    fun cleanEntryPath(raw: String): String? {
        val norm = raw.replace('\\', '/').trimStart('/')
        if (norm.isEmpty()) return null
        val parts = norm.split('/')
        for (p in parts) {
            if (p == "..") return null
        }
        return norm
    }

    /** 0 means no cap on the total size or on the number of files. */
    const val DEFAULT_MAX_BYTES = 0L
    const val DEFAULT_MAX_ENTRIES = 0
    const val DEFAULT_MAX_RATIO = 1000L
    const val DEFAULT_RATIO_FLOOR_BYTES = 100L * 1024L * 1024L
    private const val SPACE_MARGIN = 16L * 1024L * 1024L
    const val DEFAULT_MAX_ENTRY_READ_BYTES = 16L * 1024L * 1024L
}
