package com.whatcode.search

import java.io.File
import java.io.FileOutputStream

/**
 * One file of a replace that can be put back. [uri] says where it is, [path] is what to call it in a message,
 * [backup] is the name of the file that holds its text from before, and [before] and [after] are the [Stamp]s of the
 * text before the replace and the text the replace wrote. [finished] is false while the write has not been checked:
 * the file may then hold only part of the new text.
 */
class UndoEntry(
    val uri: String,
    val path: String,
    val backup: String,
    val before: Stamp,
    val after: Stamp,
    val finished: Boolean = true,
)

/** What to do with one file when the replace is undone. */
enum class UndoAction {
    /** It still holds what the replace wrote: put the old text back. */
    RESTORE,

    /** It holds the old text already (the replace never got to it): nothing to do. */
    UNCHANGED,

    /** It holds something else, edited since: leave it alone and say so. */
    CHANGED,
}

/**
 * The one rule of an undo: a file is only touched when it still holds what the replace wrote, or when that write was
 * never finished, which leaves it holding neither text.
 */
object UndoRules {
    fun action(entry: UndoEntry, current: Stamp?): UndoAction = when (current) {
        null -> UndoAction.CHANGED
        entry.after -> UndoAction.RESTORE
        entry.before -> UndoAction.UNCHANGED
        else -> if (entry.finished) UndoAction.CHANGED else UndoAction.RESTORE
    }
}

/**
 * The text of the files from before the last replace, kept in [dir] so that the replace can be undone, also after the
 * app was stopped. There is room for one replace: starting another one throws the old copy away. A file is written to
 * the list ([add]) before the replace touches it, so a replace that was cut short can still be undone for the files
 * it did reach. Only java.io here (unit tested).
 */
class ReplaceUndoStore(private val dir: File) {

    /** The last replace: what it was called, when it was made and its files, in the order they were replaced. */
    class Session(val label: String, val time: Long, val entries: List<UndoEntry>)

    private var next = 0

    private val manifest: File get() = File(dir, MANIFEST)

    /** Throws the old copy away and starts a new one. */
    fun begin(label: String, time: Long) {
        clear()
        dir.mkdirs()
        next = 0
        append("$HEADER\t$time\t${escape(label)}\n")
    }

    /** Keeps [bytes] and returns the name to give to [UndoEntry]. The copy is on the disk when this returns. */
    fun backup(bytes: ByteArray): String {
        val name = "b${next++}"
        FileOutputStream(File(dir, name)).use {
            it.write(bytes)
            it.fd.sync()
        }
        return name
    }

    /** Adds [entry] to the list. It is on the disk when this returns. */
    fun add(entry: UndoEntry) {
        append(
            listOf(
                "E", escape(entry.uri), escape(entry.path), escape(entry.backup),
                entry.before.size, entry.before.crc, entry.after.size, entry.after.crc,
            ).joinToString("\t") + "\n",
        )
    }

    /** Notes that the file whose copy is [backup] was written and read back as meant. */
    fun finished(backup: String) {
        append("D\t${escape(backup)}\n")
    }

    /** The last replace, or null when there is none (or its list cannot be read). Lines that cannot be read are left out. */
    fun session(): Session? {
        val lines = try {
            manifest.readLines(Charsets.UTF_8)
        } catch (_: Exception) {
            return null
        }
        val head = lines.firstOrNull()?.split('\t') ?: return null
        if (head.size < 3 || head[0] != HEADER) return null
        val time = head[1].toLongOrNull() ?: return null
        val done = lines.filter { it.startsWith("D\t") }.map { unescape(it.substring(2)) }.toSet()
        val entries = lines.drop(1).mapNotNull { line ->
            val p = line.split('\t')
            if (p.size != 8 || p[0] != "E") return@mapNotNull null
            val bs = p[4].toIntOrNull() ?: return@mapNotNull null
            val bc = p[5].toLongOrNull() ?: return@mapNotNull null
            val asz = p[6].toIntOrNull() ?: return@mapNotNull null
            val ac = p[7].toLongOrNull() ?: return@mapNotNull null
            val backup = unescape(p[3])
            UndoEntry(unescape(p[1]), unescape(p[2]), backup, Stamp(bs, bc), Stamp(asz, ac), backup in done)
        }
        return Session(unescape(head[2]), time, entries)
    }

    /** The text the file had before the replace; null if the copy is gone or is not what it was. */
    fun bytes(entry: UndoEntry): ByteArray? {
        if (entry.backup.contains('/') || entry.backup.contains('\\')) return null
        val bytes = try {
            File(dir, entry.backup).readBytes()
        } catch (_: Exception) {
            return null
        }
        return if (Stamp.of(bytes) == entry.before) bytes else null
    }

    /** What the copies take on the disk. */
    fun bytesOnDisk(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    /** Forgets the last replace and deletes its copies. */
    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun append(text: String) {
        FileOutputStream(manifest, true).use {
            it.write(text.toByteArray(Charsets.UTF_8))
            it.fd.sync()
        }
    }

    companion object {
        private const val MANIFEST = "manifest.txt"
        private const val HEADER = "WCUNDO1"

        /** The most that the copies of one replace may take. A replace that needs more is not started. */
        const val MAX_BYTES = 64L * 1024 * 1024

        fun fits(bytes: Long): Boolean = bytes <= MAX_BYTES

        /** Tabs and line ends cannot be in a field of the list, so they are written as \t, \n and \r (and \ as \\). */
        internal fun escape(s: String): String =
            s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

        internal fun unescape(s: String): String {
            if (!s.contains('\\')) return s
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (val n = s[i + 1]) {
                        't' -> out.append('\t')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        else -> out.append(n)
                    }
                    i += 2
                } else {
                    out.append(c)
                    i++
                }
            }
            return out.toString()
        }
    }
}
