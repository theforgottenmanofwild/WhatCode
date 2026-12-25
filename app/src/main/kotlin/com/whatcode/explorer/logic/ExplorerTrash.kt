package com.whatcode.explorer.logic

import com.whatcode.files.FileOpException
import com.whatcode.files.FileOps
import java.io.File
import java.nio.file.Files
import java.util.UUID

/**
 * Pure JVM Trash store: moves deleted files and folders into a trash folder while recording their original path so
 * they can be browsed, restored, undone after delete, or emptied permanently. There is one trash folder per storage
 * volume ([TRASH_FOLDER] at its top, so a delete is a rename and never a copy) and an app-private one for what is
 * on no volume or where the volume's folder can't be made; [rootFor] picks, [listAll] puts them together. No Android
 * here (unit tested).
 */
object ExplorerTrash {

    data class TrashItem(
        val id: String,
        val originalPath: String,
        val name: String,
        val isDir: Boolean,
        val size: Long,
        val deletedAt: Long,
        /** The trash folder that holds it (where [list] found it, or [moveToTrash] put it). */
        val root: String = "",
    )

    /** The hidden folder at the top of a storage volume that holds that volume's Trash. */
    const val TRASH_FOLDER = ".WhatCodeTrash"

    private const val INDEX_FILE = "trash_index.tsv"

    /**
     * The trash folder for [source]: [TRASH_FOLDER] on the volume (one of [volumes]) that holds it, so moving there
     * is only a rename, or [privateRoot] when it is on none of them, is inside a trash folder itself, or the folder
     * can't be made or written to. A `.nomedia` file keeps gallery and music apps out of it.
     */
    fun rootFor(source: File, volumes: List<File>, privateRoot: File): File {
        val path = ExplorerPaths.normalize(source.absolutePath)
        val volume = volumes
            .filter { ExplorerPaths.isInside(path, ExplorerPaths.normalize(it.path)) }
            .maxByOrNull { ExplorerPaths.normalize(it.path).length }
            ?: return privateRoot
        val trash = File(volume, TRASH_FOLDER)
        if (ExplorerPaths.isInside(path, ExplorerPaths.normalize(trash.path))) return privateRoot
        return try {
            if (!trash.isDirectory && !trash.mkdirs()) return privateRoot
            if (!trash.canWrite()) return privateRoot
            val marker = File(trash, ".nomedia")
            if (!marker.exists()) marker.createNewFile()
            trash
        } catch (_: Exception) {
            privateRoot
        }
    }

    /** Every trash folder that exists: the ones on [volumes] and [privateRoot]. */
    fun roots(volumes: List<File>, privateRoot: File): List<File> =
        (volumes.map { File(it, TRASH_FOLDER) }.filter { it.isDirectory } + privateRoot).distinctBy { it.absolutePath }

    /** What is in all of [roots], newest first. */
    fun listAll(roots: List<File>): List<TrashItem> =
        roots.flatMap { list(it) }.sortedByDescending { it.deletedAt }

    /** Empties all of [roots]. Returns how many items were removed. */
    fun emptyAll(roots: List<File>): Int = roots.sumOf { empty(it) }

    fun list(trashRoot: File): List<TrashItem> {
        val index = File(trashRoot, INDEX_FILE)
        if (!index.isFile) return emptyList()
        val items = ArrayList<TrashItem>()
        for (line in index.readLines(Charsets.UTF_8)) {
            val parts = line.split('\t')
            if (parts.size < 6) continue
            val id = parts[0]
            val stored = File(trashRoot, id)
            if (!stored.exists() && !Files.isSymbolicLink(stored.toPath())) continue
            items.add(
                TrashItem(
                    id = id,
                    originalPath = unescape(parts[1]),
                    name = unescape(parts[2]),
                    isDir = parts[3] == "1",
                    size = parts[4].toLongOrNull() ?: 0L,
                    deletedAt = parts[5].toLongOrNull() ?: 0L,
                    root = trashRoot.path,
                )
            )
        }
        return items.sortedByDescending { it.deletedAt }
    }

    /**
     * Moves [source] into [trashRoot] and records metadata for restoring or undoing later. The record is written
     * before the move, so a crash in between can't leave something in Trash that is not listed. On the same volume the
     * move is a rename; otherwise it is copied (stopping at once when [cancelled]) and the original deleted.
     */
    @Synchronized
    fun moveToTrash(
        source: File,
        trashRoot: File,
        now: Long = System.currentTimeMillis(),
        cancelled: () -> Boolean = { false },
    ): TrashItem {
        val isLink = Files.isSymbolicLink(source.toPath())
        if (!isLink && !source.exists()) throw FileOpException("${source.name} is no longer there")
        if (!trashRoot.exists() && !trashRoot.mkdirs()) throw FileOpException("Couldn't open Trash folder")
        val id = "${now}_${UUID.randomUUID().toString().take(8)}"
        val stored = File(trashRoot, id)
        val isDir = !isLink && source.isDirectory
        val size = if (isDir) FileOps.measure(source, cancelled)?.bytes ?: throw FileOpException("Cancelled") else if (!isLink) source.length() else 0L
        val item = TrashItem(id, ExplorerPaths.normalize(source.path), source.name, isDir, size, now, trashRoot.path)
        val before = list(trashRoot)
        writeIndex(trashRoot, before + item)
        try {
            if (!source.renameTo(stored)) {
                if (isLink) {
                    Files.copy(source.toPath(), stored.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    source.delete()
                } else {
                    val moved = FileOps.copy(source, trashRoot, FileOps.Clash.KEEP_BOTH, cancelled)
                        ?: throw FileOpException("Couldn't move ${source.name} to Trash")
                    if (!moved.renameTo(stored)) {
                        FileOps.delete(moved)
                        throw FileOpException("Couldn't move ${source.name} to Trash")
                    }
                    FileOps.delete(source)
                }
            }
        } catch (e: Exception) {
            writeIndex(trashRoot, before)
            throw e
        }
        return item
    }

    /** Restores [item] from [trashRoot] back to its original folder (or [overrideDestDir] if given). */
    @Synchronized
    fun restore(item: TrashItem, trashRoot: File, overrideDestDir: File? = null, clash: FileOps.Clash = FileOps.Clash.KEEP_BOTH): File {
        val stored = File(trashRoot, item.id)
        if (!stored.exists() && !Files.isSymbolicLink(stored.toPath())) {
            removeIndexEntry(trashRoot, item.id)
            throw FileOpException("${item.name} is no longer in Trash")
        }
        val origFile = File(item.originalPath)
        val destDir = overrideDestDir ?: origFile.parentFile ?: throw FileOpException("Original folder is missing")
        if (!destDir.exists() && !destDir.mkdirs()) throw FileOpException("Couldn't restore folder ${destDir.name}")
        val restored = if (Files.isSymbolicLink(stored.toPath())) {
            val target = File(destDir, item.name)
            Files.copy(stored.toPath(), target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
            stored.delete()
            target
        } else {
            val want = File(destDir, item.name)
            val finalTarget = when {
                !want.exists() -> want
                clash == FileOps.Clash.REPLACE -> {
                    FileOps.delete(want)
                    want
                }
                clash == FileOps.Clash.SKIP -> return want
                else -> {
                    val unique = com.whatcode.files.FileNames.unique(item.name, item.isDir) { File(destDir, it).exists() }
                    File(destDir, unique)
                }
            }
            if (stored.renameTo(finalTarget)) {
                finalTarget
            } else {
                val copied = FileOps.copy(stored, destDir, clash)
                    ?: throw FileOpException("Couldn't restore ${item.name}")
                FileOps.delete(stored)
                if (copied.name != finalTarget.name) {
                    val renamed = File(destDir, finalTarget.name)
                    if (!renamed.exists() && copied.renameTo(renamed)) renamed else copied
                } else {
                    copied
                }
            }
        }
        removeIndexEntry(trashRoot, item.id)
        return restored
    }

    /** Permanently deletes one [item] from Trash. */
    @Synchronized
    fun deleteFromTrash(item: TrashItem, trashRoot: File) {
        val stored = File(trashRoot, item.id)
        if (stored.exists() || Files.isSymbolicLink(stored.toPath())) FileOps.delete(stored)
        removeIndexEntry(trashRoot, item.id)
    }

    /** Empties all entries in [trashRoot]. Returns count of deleted entries. */
    @Synchronized
    fun empty(trashRoot: File): Int {
        val current = list(trashRoot)
        for (item in current) {
            val stored = File(trashRoot, item.id)
            if (stored.exists() || Files.isSymbolicLink(stored.toPath())) {
                try {
                    FileOps.delete(stored)
                } catch (_: Exception) {
                }
            }
        }
        File(trashRoot, INDEX_FILE).delete()
        return current.size
    }

    /**
     * Deletes for good what has been in [roots] for more than [maxDays] days, then the oldest items until what is left
     * holds no more than [maxMegabytes]. A limit of 0 is off. Returns how many items were removed.
     */
    @Synchronized
    fun purge(roots: List<File>, maxDays: Int, maxMegabytes: Int, now: Long = System.currentTimeMillis()): Int {
        if (maxDays <= 0 && maxMegabytes <= 0) return 0
        var kept = 0L
        var full = false
        var removed = 0
        for (item in listAll(roots)) {
            val old = maxDays > 0 && now - item.deletedAt > maxDays * 86_400_000L
            if (!old && maxMegabytes > 0 && kept + item.size > maxMegabytes * 1_048_576L) full = true
            if (old || full) {
                try {
                    deleteFromTrash(item, File(item.root))
                    removed++
                } catch (_: Exception) {
                }
            } else {
                kept += item.size
            }
        }
        return removed
    }

    fun storedFile(trashRoot: File, item: TrashItem): File = File(trashRoot, item.id)

    private fun removeIndexEntry(trashRoot: File, id: String) {
        writeIndex(trashRoot, list(trashRoot).filter { it.id != id })
    }

    private fun writeIndex(trashRoot: File, items: List<TrashItem>) {
        if (!trashRoot.exists()) trashRoot.mkdirs()
        val text = items.joinToString("\n") {
            "${it.id}\t${escape(it.originalPath)}\t${escape(it.name)}\t${if (it.isDir) "1" else "0"}\t${it.size}\t${it.deletedAt}"
        }
        val index = File(trashRoot, INDEX_FILE)
        val temp = File(trashRoot, "$INDEX_FILE.tmp")
        temp.writeText(text, Charsets.UTF_8)
        try {
            Files.move(temp.toPath(), index.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            index.writeText(text, Charsets.UTF_8)
            temp.delete()
        }
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unescape(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> sb.append('\\')
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(s[i])
                i++
            }
        }
        return sb.toString()
    }
}
