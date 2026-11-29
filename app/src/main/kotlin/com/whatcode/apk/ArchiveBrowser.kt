package com.whatcode.apk

import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.files.JobProgress
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Pure JVM archive inspection and safe extraction for `.apk`, `.zip`, `.jar` and `.aar` files. Blocks zip-slip path
 * escapes and protects against zip bombs using both declared limits and byte-counted streaming checks.
 */
object ArchiveBrowser {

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

    enum class ClashMode { OVERWRITE, SKIP, KEEP_BOTH }

    /** What to do with a file that is already there, as answered in the Overwrite box. */
    enum class ClashAction { REPLACE, SKIP, RENAME, CANCEL }

    /** The file in the archive ([newSize], [newTime]) against the one already in the folder ([oldSize], [oldTime]). */
    class ClashQuery(val path: String, val newSize: Long, val newTime: Long, val oldSize: Long, val oldTime: Long)

    /** The answer; [applyToAll] keeps it for every later file that is already there. */
    class ClashAnswer(val action: ClashAction, val applyToAll: Boolean = false)

    fun isArchive(name: String): Boolean {
        val low = name.lowercase(Locale.ROOT)
        return low.endsWith(".apk") || low.endsWith(".zip") || low.endsWith(".jar") || low.endsWith(".aar")
    }

    /**
     * Lists direct child entries inside [archiveFile] under [subFolder] (`""` for archive root), formatted as
     * [ExplorerSort.Entry] items so the explorer can reuse its sorting and layouts directly.
     */
    fun listFolder(archiveFile: File, subFolder: String): List<ExplorerSort.Entry> {
        val prefix = normalizeFolder(subFolder)
        val dirs = LinkedHashMap<String, ExplorerSort.Entry>()
        val files = ArrayList<ExplorerSort.Entry>()

        ZipFile(archiveFile).use { zip ->
            val e = zip.entries()
            while (e.hasMoreElements()) {
                val entry = e.nextElement()
                val clean = cleanEntryPath(entry.name) ?: continue
                if (prefix.isNotEmpty() && !clean.startsWith(prefix)) continue
                val rest = clean.substring(prefix.length)
                if (rest.isEmpty()) continue
                val slash = rest.indexOf('/')
                if (slash >= 0) {
                    val dirName = rest.substring(0, slash)
                    if (dirName.isNotEmpty()) {
                        val full = prefix + dirName + "/"
                        if (!dirs.containsKey(full)) {
                            dirs[full] = ExplorerSort.Entry(
                                name = dirName,
                                path = full,
                                isDir = true,
                                size = 0L,
                                modified = maxOf(0L, entry.time),
                                count = -1,
                            )
                        }
                    }
                } else if (!entry.isDirectory) {
                    files.add(
                        ExplorerSort.Entry(
                            name = rest,
                            path = clean,
                            isDir = false,
                            size = maxOf(0L, entry.size),
                            modified = maxOf(0L, entry.time),
                            count = -1,
                        )
                    )
                }
            }
        }
        return dirs.values + files
    }

    /** Reads one entry's bytes from [archiveFile], aborting if its decompressed size exceeds [maxBytes]. */
    fun readEntryBytes(archiveFile: File, entryPath: String, maxBytes: Long = DEFAULT_MAX_ENTRY_READ_BYTES): ByteArray {
        val target = cleanEntryPath(entryPath)?.trimEnd('/') ?: throw IllegalArgumentException("Invalid archive path")
        ZipFile(archiveFile).use { zip ->
            val entry = zip.getEntry(target) ?: zip.getEntry(entryPath) ?: throw IllegalArgumentException("Entry not found: $entryPath")
            if (entry.size > maxBytes) throw SecurityException("Entry exceeds the ${maxBytes / (1024 * 1024)} MB limit")
            val out = ByteArrayOutputStream(entry.size.coerceIn(256L, 64 * 1024L).toInt())
            val buf = ByteArray(16 * 1024)
            var total = 0L
            zip.getInputStream(entry).use { input ->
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
     * extracted left in place.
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

        ZipFile(archiveFile).use { zip ->
            val all = zip.entries()
            val selected = ArrayList<Pair<ZipEntry, String>>()
            var declaredSum = 0L
            var entriesSeen = 0
            while (all.hasMoreElements()) {
                if (cancelled()) return ExtractSummary(0, 0, 0, cancelled = true)
                val entry = all.nextElement()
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
                selected.add(entry to relPath)
            }
            val packed = archiveFile.length()
            if (declaredSum > limits.ratioFloorBytes && packed > 0 && declaredSum / packed > limits.maxRatio) {
                throw SecurityException("Archive unpacks to ${declaredSum / packed} times its size (possible zip bomb)")
            }
            val free = destDir.usableSpace
            if (declaredSum > 0 && free > 0 && declaredSum + SPACE_MARGIN > free) {
                throw IOException(
                    "Not enough free space: needs ${ExplorerSort.sizeLabel(declaredSum, decimal = false)}, " +
                        "has ${ExplorerSort.sizeLabel(free, decimal = false)}",
                )
            }
            progress?.setTotal(declaredSum)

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

            var sticky: ClashAction? = null
            val buf = ByteArray(128 * 1024)
            for ((entry, relPath) in selected) {
                if (cancelled()) {
                    stopped = true
                    break
                }
                val rawOut = lexicalTarget(destPath, relPath)!!
                if (entry.isDirectory) {
                    ensureDir(rawOut)
                    continue
                }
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
                            break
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
                    skipped++
                    progress?.add(maxOf(0L, entry.size))
                    continue
                }
                var entryBytes = 0L
                // A new file is written where it belongs and removed again if the job stops or fails. Only a file that
                // replaces another goes under a short hidden name and is renamed once whole, so the old one is never
                // damaged. (A rename per file is slow on shared storage, so it is not paid for new files.)
                val partial = if (replacing) File(target.parentFile ?: destDir, ".wc${System.nanoTime()}.part") else target
                try {
                    zip.getInputStream(entry).use { input ->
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
                                val packedEntry = entry.compressedSize
                                if (packedEntry > 0 && entryBytes > limits.ratioFloorBytes && entryBytes / packedEntry > limits.maxRatio) {
                                    throw SecurityException("A file unpacks to far more than it should (possible zip bomb)")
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
                } catch (e: Exception) {
                    partial.delete()
                    error = "${relPath.substringAfterLast('/')}: ${e.message ?: e.javaClass.simpleName}"
                    break
                }
                if (stopped) {
                    partial.delete()
                    break
                }
                filesOut++
            }
        }
        return ExtractSummary(filesOut, totalBytes, skipped, error, stopped, blocked, (System.nanoTime() - startedAt - waitedNs) / 1_000_000)
    }

    /**
     * Compresses [sources] into [destZip], never following symbolic links inside folders. Cleans up partial output if
     * cancelled or on error.
     */
    fun compress(
        sources: List<File>,
        destZip: File,
        cancelled: () -> Boolean = { false },
        onProgress: (filesAdded: Int, bytesWritten: Long) -> Unit = { _, _ -> },
        progress: JobProgress? = null,
    ): ExtractSummary {
        val startedAt = System.nanoTime()
        destZip.parentFile?.mkdirs()
        var filesAdded = 0
        var bytesWritten = 0L
        val buf = ByteArray(128 * 1024)
        var completed = false
        // The archive must never be packed into itself. Its real path is worked out once, not for every file.
        val outReal = destZip.canonicalFile
        val followLinks = emptyArray<LinkOption>()
        val keepLinks = arrayOf(LinkOption.NOFOLLOW_LINKS)
        try {
            // Buffered: the zip stream writes headers and compressed pieces a few hundred bytes at a time, and each of
            // those would otherwise be its own write to the disk.
            ZipOutputStream(BufferedOutputStream(FileOutputStream(destZip), 256 * 1024)).use { zos ->
                /**
                 * [real] is the file's real path. Below a top item it is just the folder's real path plus the name,
                 * since links are skipped there, so no per-file lookup is needed. One look at the file's attributes
                 * tells link, folder, plain file and date at once.
                 */
                fun writeEntry(file: File, real: File, entryPath: String, top: Boolean) {
                    if (cancelled()) return
                    val attrs = try {
                        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, *(if (top) followLinks else keepLinks))
                    } catch (_: IOException) {
                        return
                    }
                    if (!top && attrs.isSymbolicLink) return
                    if (real == outReal) return
                    val clean = cleanEntryPath(entryPath) ?: return
                    val time = maxOf(0L, attrs.lastModifiedTime().toMillis())
                    if (attrs.isDirectory) {
                        val dirPath = if (clean.endsWith("/")) clean else "$clean/"
                        zos.putNextEntry(ZipEntry(dirPath).apply { this.time = time })
                        zos.closeEntry()
                        val kids = file.listFiles() ?: return
                        for (kid in kids) {
                            if (cancelled()) break
                            writeEntry(kid, File(real, kid.name), dirPath + kid.name, top = false)
                        }
                    } else if (attrs.isRegularFile) {
                        zos.putNextEntry(ZipEntry(clean.trimEnd('/')).apply { this.time = time })
                        progress?.current = file.name
                        FileInputStream(file).use { input ->
                            while (true) {
                                if (cancelled()) break
                                val n = input.read(buf)
                                if (n < 0) break
                                zos.write(buf, 0, n)
                                bytesWritten += n
                                progress?.add(n.toLong())
                            }
                        }
                        zos.closeEntry()
                        filesAdded++
                        onProgress(filesAdded, bytesWritten)
                    }
                }
                for (src in sources) {
                    if (cancelled()) break
                    if (!src.exists() && !Files.isSymbolicLink(src.toPath())) continue
                    writeEntry(src, src.canonicalFile, src.name, top = true)
                }
            }
            completed = !cancelled()
        } finally {
            if (!completed) destZip.delete()
        }
        return ExtractSummary(filesAdded, bytesWritten, 0, elapsedMs = (System.nanoTime() - startedAt) / 1_000_000)
    }

    private fun resolveClash(target: File, mode: ClashMode): File? {
        if (!target.exists()) return target
        return when (mode) {
            ClashMode.OVERWRITE -> target
            ClashMode.SKIP -> null
            ClashMode.KEEP_BOTH -> uniqueName(target)
        }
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
    const val DEFAULT_RATIO_FLOOR_BYTES = 1024L * 1024L * 1024L
    private const val SPACE_MARGIN = 16L * 1024L * 1024L
    const val DEFAULT_MAX_ENTRY_READ_BYTES = 16L * 1024L * 1024L
}
