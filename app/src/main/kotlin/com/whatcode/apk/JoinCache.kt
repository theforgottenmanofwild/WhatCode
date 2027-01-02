package com.whatcode.apk

import com.whatcode.files.JobProgress
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** The user stopped an archive from being opened. */
class JoinCancelledException : IOException("Cancelled")

/**
 * The temporary copy made to read a split or locked archive: built with progress and Cancel, checked for space first,
 * and kept for as long as that archive is being browsed, so it is not built again for every folder. No Android here
 * (unit tested).
 */
internal object JoinCache {

    private class Watch(val progress: JobProgress?, val cancelled: () -> Boolean)

    /** A built copy and what the build found out about it. */
    class Copy(val key: String, val source: File, val folder: File, val file: File) {
        var info: Any? = null
        var users = 0
    }

    private val watching = ThreadLocal<Watch>()
    private var kept: Copy? = null

    /** The archive being browsed: only its copy stays after its reader is closed. */
    private var browsing: File? = null

    /** Runs [work] with [progress] and [cancelled] for any copy it has to build on this thread. */
    fun <T> watch(progress: JobProgress?, cancelled: () -> Boolean, work: () -> T): T {
        val before = watching.get()
        watching.set(Watch(progress, cancelled))
        try {
            return work()
        } finally {
            watching.set(before)
        }
    }

    /** Counts [bytes] of a copy as done, and stops it when Cancel was pressed. */
    fun tick(bytes: Long) {
        val watch = watching.get() ?: return
        if (watch.cancelled()) throw JoinCancelledException()
        if (bytes > 0) watch.progress?.add(bytes)
    }

    /** Held while a copy is built, so two are never built at once. Never taken by the main thread. */
    private val building = Any()

    @Synchronized
    fun browse(archive: File?) {
        browsing = archive?.absoluteFile
        val copy = kept ?: return
        if (copy.source != browsing && copy.users == 0) drop(copy)
    }

    /**
     * The copy of [source], made from [pieces] with [build] unless the kept one still fits. [space] is how many times the
     * size of the pieces has to be free while it is built. Give it back with [release].
     */
    fun acquire(source: File, pieces: List<File>, password: String, name: String, space: Int, build: (Copy) -> Unit): Copy =
        synchronized(building) {
            val key = pieces.joinToString("|") { "${it.absolutePath}:${it.length()}:${it.lastModified()}" } + "|" + password
            reuse(key) ?: run {
                val size = pieces.sumOf { it.length() }
                val folder = Files.createTempDirectory(PREFIX).toFile()
                val copy = Copy(key, source.absoluteFile, folder, File(folder, name))
                try {
                    val need = size * space
                    if (folder.usableSpace < need) {
                        throw IOException("Not enough free space to open this archive: it needs about ${need / (1024 * 1024) + 1} MB.")
                    }
                    val progress = watching.get()?.progress
                    val before = progress?.total ?: 0L
                    progress?.begin(JobProgress.Unit.BYTES, size)
                    build(copy)
                    // The bar goes back to what the job was counting.
                    progress?.begin(JobProgress.Unit.BYTES, before)
                } catch (e: Throwable) {
                    folder.deleteRecursively()
                    throw e
                }
                keep(copy)
            }
        }

    @Synchronized
    private fun reuse(key: String): Copy? {
        val copy = kept ?: return null
        if (copy.key == key && copy.file.isFile) {
            copy.users++
            return copy
        }
        if (copy.users == 0) drop(copy)
        return null
    }

    @Synchronized
    private fun keep(copy: Copy): Copy {
        copy.users = 1
        if (kept == null) kept = copy
        return copy
    }

    @Synchronized
    fun release(copy: Copy) {
        copy.users--
        if (copy.users <= 0 && (copy !== kept || copy.source != browsing)) drop(copy)
    }

    private fun drop(copy: Copy) {
        copy.folder.deleteRecursively()
        if (kept === copy) kept = null
    }

    private const val PREFIX = "whatcode-joined"

    // Copies left behind by a closed app, which may be decrypted ones, go the first time this is used.
    init {
        File(System.getProperty("java.io.tmpdir").orEmpty()).listFiles { f -> f.name.startsWith(PREFIX) }
            ?.forEach { it.deleteRecursively() }
    }
}
