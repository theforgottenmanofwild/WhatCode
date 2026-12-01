package com.whatcode.files

import java.io.File
import java.net.URLDecoder

/**
 * A folder the code editor can have open besides one picked with Android's folder picker: a folder on the phone's own
 * storage, a folder in Termux, or a folder on a server. [path] is the folder's own path there. No Android here (unit
 * tested).
 */
sealed class FolderSource {
    abstract val path: String

    /** A folder of the phone's own storage, read with plain file access. */
    data class Phone(override val path: String) : FolderSource()

    /** A folder in Termux, read through the Termux file server. */
    data class Termux(override val path: String) : FolderSource()

    /** A folder on the server of the saved connection [connectionId]. */
    data class Remote(val connectionId: String, val connectionName: String, override val path: String) : FolderSource()

    /** The name the sidebar shows for the folder. */
    val label: String
        get() {
            val last = path.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }
            return if (this is Remote) "$connectionName: $last" else last
        }

    /** The folder's path on the phone, for Git and Run, or null when it is on a server and nothing here can run in it. */
    val localPath: String? get() = if (this is Remote) null else path

    /** True when the files can be read as text on this phone, so that Search in files can look through them. */
    val searchable: Boolean get() = this is Phone

    /** True when a walk of the whole folder (Find file) is cheap enough to do. */
    val walkable: Boolean get() = this !is Remote
}

/** The addresses of files in the folders of a [FolderSource], and how a source is written down to be remembered. */
object FolderAddress {
    private const val TERMUX = "whatcode-termux://"
    private const val REMOTE = "whatcode-remote://"

    /** What an address of a file in Termux or on a server points at. */
    sealed class Target {
        class TermuxFile(val path: String) : Target()
        class RemoteFile(val connectionId: String, val path: String) : Target()
    }

    /** The address of the file or folder [path] of [source], or null for a folder of the phone (those use file addresses). */
    fun of(source: FolderSource, path: String): String? = when (source) {
        is FolderSource.Phone -> null
        is FolderSource.Termux -> termux(path)
        is FolderSource.Remote -> remote(source.connectionId, path)
    }

    fun termux(path: String): String = TERMUX + encode(path)

    fun remote(connectionId: String, path: String): String = REMOTE + encode(connectionId) + encode(path)

    /** What [address] points at, or null when it is not one of ours. */
    fun parse(address: String): Target? = when {
        address.startsWith(TERMUX) -> Target.TermuxFile(decode(address.removePrefix(TERMUX)))
        address.startsWith(REMOTE) -> {
            val rest = address.removePrefix(REMOTE)
            val slash = rest.indexOf('/')
            if (slash <= 0) null else Target.RemoteFile(decode(rest.substring(0, slash)), decode(rest.substring(slash)))
        }
        else -> null
    }

    /** [source] as one line of text that [read] turns back into it. */
    fun write(source: FolderSource): String = when (source) {
        is FolderSource.Phone -> "phone ${encode(source.path)}"
        is FolderSource.Termux -> "termux ${encode(source.path)}"
        is FolderSource.Remote -> "remote ${encode(source.connectionId)} ${encode(source.connectionName)} ${encode(source.path)}"
    }

    /** The source that [write] made [line] from, or null for anything else. */
    fun read(line: String?): FolderSource? {
        if (line.isNullOrBlank()) return null
        val parts = line.trim().split(' ')
        return try {
            when {
                parts.size == 2 && parts[0] == "phone" -> FolderSource.Phone(decode(parts[1]))
                parts.size == 2 && parts[0] == "termux" -> FolderSource.Termux(decode(parts[1]))
                parts.size == 4 && parts[0] == "remote" -> FolderSource.Remote(decode(parts[1]), decode(parts[2]), decode(parts[3]))
                else -> null
            }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** Percent-encodes everything but letters, digits and `-._~/`, so a path never holds a space, `?`, `#` or `+`. */
    internal fun encode(text: String): String {
        val sb = StringBuilder()
        for (b in text.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xff
            if (c < 128 && (c.toChar().isLetterOrDigit() || c.toChar() in "-._~/")) sb.append(c.toChar())
            else sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
        return sb.toString()
    }

    internal fun decode(text: String): String = URLDecoder.decode(text, "UTF-8")
}

/** One file or folder listed in a folder of a [FolderSource]. [id] is its full path. */
class FolderEntry(val id: String, val name: String, val isDir: Boolean, val size: Long)

/** Reads the folders of a [FolderSource]. A call blocks, so it is made off the main thread, and a failure is thrown. */
interface FolderLister {
    fun list(path: String): List<FolderEntry>
}

/** Lists a folder of the phone's own storage. */
class PhoneLister : FolderLister {
    override fun list(path: String): List<FolderEntry> {
        val dir = File(path)
        val names = dir.listFiles() ?: throw java.io.IOException("Cannot read $path")
        return names.map { FolderEntry(it.absolutePath, it.name, it.isDirectory, if (it.isDirectory) -1L else it.length()) }
    }
}
