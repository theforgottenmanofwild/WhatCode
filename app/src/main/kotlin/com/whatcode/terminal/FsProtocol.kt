package com.whatcode.terminal

import com.whatcode.settings.SettingsBackup
import java.net.URLEncoder
import java.util.Base64

/** One thing in a folder of Termux, as the server's file view describes it. */
class FsEntry(
    val name: String,
    /** `file`, `dir`, `link` or `other`. */
    val kind: String,
    val size: Long,
    val modified: Long,
    /** Like `rwxr-xr-x`. */
    val mode: String,
    /** Where a link points, as it is written in the link. */
    val target: String?,
    /** What a link points at: `file`, `dir`, `other` or `missing`. */
    val targetKind: String?,
    val uid: Int,
) {
    val isLink: Boolean get() = kind == "link"

    /** A folder, or a link that leads to one: both open as a folder. */
    val isDir: Boolean get() = kind == "dir" || (isLink && targetKind == "dir")

    /** A regular file, or a link that leads to one. */
    val isFile: Boolean get() = kind == "file" || (isLink && targetKind == "file")
}

class FsListing(val path: String, val entries: List<FsEntry>, val truncated: Boolean)

/**
 * One piece of a file: [length] bytes from [offset], of a file of [size] bytes. [eof] is true when nothing follows.
 * [modified] is when the file was last changed.
 */
class FsChunk(
    val path: String,
    val size: Long,
    val offset: Long,
    val length: Int,
    val eof: Boolean,
    val data: ByteArray,
    val modified: Long = 0,
)

/** A file after it was saved: [modified] is what the next save of it checks against. */
class FsSaved(val path: String, val size: Long, val modified: Long)

/** One thing in the Trash: [original] is the path it was deleted from. */
class FsTrashItem(val id: String, val name: String, val original: String, val deleted: Long, val isDir: Boolean)

/** What is in the Trash, newest first, and the folder that holds it. */
class FsTrash(val root: String, val items: List<FsTrashItem>)

/** What to do when the name a copy, move or restore wants is already taken. */
enum class FsClash(val word: String) { FAIL("fail"), REPLACE("replace"), KEEP_BOTH("keepboth") }

/** Where Termux lives: the places the view starts from. */
class FsInfo(val home: String, val prefix: String, val tmp: String, val version: String)

/** What one thing is, from a `stat` request. */
class FsStat(val path: String, val entry: FsEntry)

/**
 * Why a request failed. [code] is one of the server's (`missing`, `denied`, `notdir`, `loop`, `isdir`, `special`,
 * `exists`, `protected`, `inside`, `intrash`, `changed`, `bad`, `failed`) or one the app adds: `offline` (the server
 * cannot be reached), `old` (the server is older than the app and cannot do this), `protocol` (the answer was not
 * understood), `unsure` (the connection dropped after a change was asked for) and `cancelled`.
 */
class FsFailure(val code: String, val message: String) {

    /** The failure in plain words, for the screen. */
    fun words(): String = when (code) {
        "missing" -> "This is not there any more."
        "denied" -> "Termux does not let WhatCode do this."
        "notdir" -> "This is not a folder."
        "loop" -> "This link leads back to itself."
        "isdir" -> "This is a folder."
        "special" -> "This is not a regular file, but a device, a pipe or a socket."
        "offline" -> "WhatCode cannot reach the server in Termux."
        "old" -> "The server in Termux is older than this app and cannot do this yet."
        "exists" -> "Something with this name is already there."
        "protected" -> "This place cannot be deleted, moved or replaced."
        "inside" -> "A folder cannot be put into itself."
        "intrash" -> "This is already in the Trash."
        "changed" -> "The file was changed after you opened it."
        "unsure" -> "The connection dropped, so it is not known whether this was done. Check before trying again."
        "protocol" -> "The server's answer was not understood."
        "cancelled" -> "Cancelled."
        else -> message.ifBlank { "The request failed." }
    }
}

/** An answer of the server, still as a map: [id] says which request it answers. */
class FsReply(val id: Long, val ok: Boolean, val body: Map<*, *>, val failure: FsFailure?)

/** The addresses and JSON messages of the file view. No Android here (unit tested). */
object FsProtocol {

    fun path(token: String): String = "/fs?token=" + URLEncoder.encode(token, "UTF-8")

    /** The text of a request. [length] 0 leaves the size of a piece to the server. [fields] are added as they are. */
    fun request(
        id: Long,
        op: String,
        path: String = "",
        offset: Long = 0,
        length: Long = 0,
        fields: Map<String, Any?> = emptyMap(),
    ): String {
        val m = LinkedHashMap<String, Any?>()
        m["id"] = id
        m["op"] = op
        if (path.isNotEmpty()) m["path"] = path
        if (op == "read") {
            m["offset"] = offset
            if (length > 0) m["length"] = length
        }
        m.putAll(fields)
        return SettingsBackup.Json.write(m)
    }

    /**
     * Whether a request may be sent a second time when its answer was lost. Looking is always safe, and so is writing
     * a piece into a part file; anything that changes real files might already have been done.
     */
    fun safeToRepeat(op: String, fields: Map<String, Any?>): Boolean = when (op) {
        "info", "list", "stat", "read", "chmod", "abort", "trashlist" -> true
        "write" -> fields["upload"] != null && fields["commit"] != true
        else -> false
    }

    /** How long to wait for the answer: copying or deleting a large folder takes far longer than looking at one. */
    fun timeoutMs(op: String): Int = when (op) {
        "move", "copy", "delete", "trash", "restore", "trashdelete" -> 10 * 60_000
        else -> 30_000
    }

    /** The answer in [text], or null if it is not one (a pong, or something else). */
    fun parse(text: String): FsReply? {
        val m = runCatching { SettingsBackup.Json.parse(text) }.getOrNull() as? Map<*, *> ?: return null
        val id = (m["id"] as? Number)?.toLong() ?: return null
        if (m["ok"] == true) return FsReply(id, true, m, null)
        val code = m["code"] as? String ?: "failed"
        val message = m["error"] as? String ?: ""
        // A server from before a request existed says it does not know it.
        if (code == "bad" && message == "Unknown request") return FsReply(id, false, m, FsFailure("old", message))
        return FsReply(id, false, m, FsFailure(code, message))
    }

    private fun long(m: Map<*, *>, key: String): Long = (m[key] as? Number)?.toLong() ?: 0L

    private fun entry(value: Any?): FsEntry? {
        val m = value as? Map<*, *> ?: return null
        val name = m["name"] as? String ?: return null
        return FsEntry(
            name = name,
            kind = m["kind"] as? String ?: "other",
            size = long(m, "size"),
            modified = long(m, "modified"),
            mode = m["mode"] as? String ?: "",
            target = m["target"] as? String,
            targetKind = m["targetKind"] as? String,
            uid = long(m, "uid").toInt(),
        )
    }

    fun listing(r: FsReply): FsListing? {
        val path = r.body["path"] as? String ?: return null
        val list = r.body["entries"] as? List<*> ?: return null
        return FsListing(path, list.mapNotNull { entry(it) }, r.body["truncated"] == true)
    }

    fun stat(r: FsReply): FsStat? {
        val path = r.body["path"] as? String ?: return null
        return FsStat(path, entry(r.body["entry"]) ?: return null)
    }

    fun chunk(r: FsReply): FsChunk? {
        val path = r.body["path"] as? String ?: return null
        val text = r.body["data"] as? String ?: return null
        val data = runCatching { Base64.getDecoder().decode(text) }.getOrNull() ?: return null
        return FsChunk(
            path, long(r.body, "size"), long(r.body, "offset"), data.size, r.body["eof"] == true, data,
            long(r.body, "modified"),
        )
    }

    /** The path an answer is about: where something was made, moved, copied or restored to. */
    fun changedPath(r: FsReply): String? = r.body["path"] as? String

    fun saved(r: FsReply): FsSaved? {
        val path = r.body["path"] as? String ?: return null
        if (r.body["size"] !is Number || r.body["modified"] !is Number) return null
        return FsSaved(path, long(r.body, "size"), long(r.body, "modified"))
    }

    private fun trashItem(value: Any?): FsTrashItem? {
        val m = value as? Map<*, *> ?: return null
        val id = m["id"] as? String ?: return null
        val name = m["name"] as? String ?: return null
        return FsTrashItem(id, name, m["original"] as? String ?: "", long(m, "deleted"), m["dir"] == true)
    }

    /** The item a `trash` request made, which is what Undo restores. */
    fun trashed(r: FsReply): FsTrashItem? = trashItem(r.body["item"])

    fun trash(r: FsReply): FsTrash? {
        val root = r.body["root"] as? String ?: return null
        val list = r.body["items"] as? List<*> ?: return null
        return FsTrash(root, list.mapNotNull { trashItem(it) })
    }

    fun count(r: FsReply): Int? = (r.body["count"] as? Number)?.toInt()

    fun info(r: FsReply): FsInfo? {
        val home = r.body["home"] as? String ?: return null
        return FsInfo(home, r.body["prefix"] as? String ?: "", r.body["tmp"] as? String ?: "", r.body["version"] as? String ?: "")
    }
}
