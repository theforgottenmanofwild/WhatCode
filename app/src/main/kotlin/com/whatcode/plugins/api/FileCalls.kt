package com.whatcode.plugins.api

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * `whatcode.fs`: the files of the open project, and nothing else. A path is relative to the project's folder. Every
 * link on the way is followed to where it really leads, and a path that ends up outside the project is turned away.
 * Git's own folder is closed (writing there can make programs run), and so is the folder the plugins are kept in.
 * No Android here (unit tested).
 */
object FileCalls {

    /** The most bytes of a file that are read. */
    const val MAX_READ = 1024 * 1024

    /** The most characters that are written at once. */
    const val MAX_WRITE = 900_000

    /** The most things of a folder that are listed. */
    const val MAX_ENTRIES = 2_000

    fun permission(method: String): String? = when (method) {
        "fs.read", "fs.list" -> "fs.read"
        "fs.write", "fs.delete" -> "fs.write"
        else -> null
    }

    private class Outside(message: String) : Exception(message)
    private class Bad(message: String) : Exception(message)

    /** [root] is the open project's folder, or null when there is none on this phone. [closed] is never reached. */
    fun run(method: String, args: Any?, root: String?, closed: File): ApiResult {
        val permission = permission(method) ?: return ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name.")
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        val path = map["path"] as? String ?: return ApiResult.invalid("\"path\" must be text.")
        if (root == null) return unavailable("Open a folder of this phone first. Termux and server folders cannot be reached.")
        return try {
            val top = File(root).toPath().toRealPath()
            when (method) {
                "fs.read" -> read(resolve(top, path, closed, true))
                "fs.list" -> list(resolve(top, path, closed, true))
                "fs.write" -> write(top, resolve(top, path, closed, true), map["text"])
                else -> delete(top, resolve(top, path, closed, false))
            }
        } catch (e: Outside) {
            ApiResult.denied(permission, e.message.orEmpty())
        } catch (e: Bad) {
            ApiResult.invalid(e.message.orEmpty())
        } catch (e: IOException) {
            unavailable("The file could not be reached (${e.javaClass.simpleName}).")
        } catch (e: SecurityException) {
            unavailable("WhatCode is not allowed to reach that file.")
        }
    }

    private fun unavailable(message: String) = ApiResult.Err(ApiError.UNAVAILABLE, message)

    /** The file or error that [locate] found. */
    class Located(val file: File?, val error: ApiResult.Err?)

    /**
     * Where a plugin's [path] really is, for a call that is not one of `fs`: the same rules (inside the open project,
     * links followed to where they lead, Git's folder and the app's own folder closed), and only a file that exists.
     */
    fun locate(permission: String, path: Any?, root: String?, closed: File): Located {
        if (path !is String || path.isBlank()) return Located(null, ApiResult.invalid("\"path\" must be text."))
        if (root == null) return Located(null, ApiResult.Err(ApiError.UNAVAILABLE, "Open a folder of this phone first. Termux and server folders cannot be reached."))
        return try {
            val top = File(root).toPath().toRealPath()
            val found = resolve(top, path, closed, true)
            if (!isFile(found)) Located(null, ApiResult.Err(ApiError.UNAVAILABLE, "There is no file of that name."))
            else Located(found.toFile(), null)
        } catch (e: Outside) {
            Located(null, ApiResult.denied(permission, e.message.orEmpty()))
        } catch (e: Bad) {
            Located(null, ApiResult.invalid(e.message.orEmpty()))
        } catch (e: IOException) {
            Located(null, ApiResult.Err(ApiError.UNAVAILABLE, "The file could not be reached (${e.javaClass.simpleName})."))
        } catch (e: SecurityException) {
            Located(null, ApiResult.Err(ApiError.UNAVAILABLE, "WhatCode is not allowed to reach that file."))
        }
    }

    /** The name that [inside] found, or the reason it did not. */
    class Inside(val path: String?, val error: ApiResult.Err?)

    /**
     * [path] as a name relative to the open project, with `/` between the parts, for a call that hands it on to git.
     * The rules are those of [locate], except that nothing has to be there (a deleted file can be staged), a link at the
     * end is the link itself and not what it leads to, and a name that git would read as more than a name (one that
     * starts with a colon) is turned away.
     */
    fun inside(permission: String, path: Any?, root: String?, closed: File): Inside {
        if (path !is String || path.isBlank()) return Inside(null, ApiResult.invalid("A path must be text."))
        if (root == null) return Inside(null, ApiResult.Err(ApiError.UNAVAILABLE, "Open a folder of this phone first. Termux and server folders cannot be reached."))
        return try {
            val top = File(root).toPath().toRealPath()
            val found = resolve(top, path, closed, false)
            if (found == top) return Inside(null, ApiResult.invalid("Name a file or folder inside the project."))
            val name = top.relativize(found).joinToString("/") { it.toString() }
            if (name.startsWith(":")) Inside(null, ApiResult.invalid("A path cannot start with a colon."))
            else Inside(name, null)
        } catch (e: Outside) {
            Inside(null, ApiResult.denied(permission, e.message.orEmpty()))
        } catch (e: Bad) {
            Inside(null, ApiResult.invalid(e.message.orEmpty()))
        } catch (e: IOException) {
            Inside(null, ApiResult.Err(ApiError.UNAVAILABLE, "The file could not be reached (${e.javaClass.simpleName})."))
        } catch (e: SecurityException) {
            Inside(null, ApiResult.Err(ApiError.UNAVAILABLE, "WhatCode is not allowed to reach that file."))
        }
    }

    /** Where [path] really is. With [followLast] false a link at the end is the thing meant, not what it points to. */
    private fun resolve(root: Path, path: String, closed: File, followLast: Boolean): Path {
        if (path.length > 4_000 || '\u0000' in path) throw Bad("That is not a path.")
        if (path.startsWith("/")) throw Outside("A path is relative to the open project.")
        val parts = path.split('/').filter { it.isNotEmpty() && it != "." }
        if (".." in parts) throw Outside("A path cannot leave the open project.")
        var at = root
        for ((i, part) in parts.withIndex()) {
            refuseGit(part)
            var next = at.resolve(part)
            if (Files.isSymbolicLink(next) && (followLast || i < parts.lastIndex)) {
                next = try {
                    next.toRealPath()
                } catch (e: IOException) {
                    throw Outside("That goes through a link that leads nowhere.")
                }
            }
            if (!next.startsWith(root)) throw Outside("That leads outside the open project.")
            root.relativize(next).forEach { refuseGit(it.toString()) }
            at = next
        }
        val kept = runCatching { closed.toPath().toRealPath() }.getOrNull()
        if (kept != null && at.startsWith(kept)) throw Outside("That folder belongs to the app.")
        return at
    }

    private fun refuseGit(name: String) {
        if (name.equals(".git", ignoreCase = true)) throw Outside("Git's own folder cannot be reached this way.")
    }

    private fun isFile(p: Path) = Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)

    private fun isFolder(p: Path) = Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)

    private fun read(file: Path): ApiResult {
        if (!isFile(file)) return unavailable("There is no file of that name.")
        val out = ByteArrayOutputStream()
        Files.newByteChannel(file, setOf(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)).use { channel ->
            val chunk = ByteBuffer.allocate(64 * 1024)
            while (channel.read(chunk) >= 0) {
                out.write(chunk.array(), 0, chunk.position())
                chunk.clear()
                if (out.size() > MAX_READ) return unavailable("The file is too large to hand to a plugin.")
            }
        }
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(out.toByteArray())).toString()
        } catch (e: CharacterCodingException) {
            return unavailable("The file is not UTF-8 text.")
        }
        return ApiResult.Ok(text)
    }

    private fun list(folder: Path): ApiResult {
        if (!isFolder(folder)) return unavailable("There is no folder of that name.")
        val found = ArrayList<Map<String, Any>>()
        Files.newDirectoryStream(folder).use { stream ->
            for (p in stream) {
                val name = p.fileName.toString()
                if (name.equals(".git", ignoreCase = true)) continue
                if (found.size == MAX_ENTRIES) return unavailable("The folder holds more than $MAX_ENTRIES things.")
                val type = when {
                    Files.isSymbolicLink(p) -> "link"
                    isFolder(p) -> "folder"
                    else -> "file"
                }
                found.add(mapOf("name" to name, "type" to type, "size" to if (type == "file") Files.size(p) else 0L))
            }
        }
        return ApiResult.Ok(found.sortedBy { it["name"] as String })
    }

    private fun write(root: Path, file: Path, text: Any?): ApiResult {
        if (text !is String) throw Bad("\"text\" must be text.")
        if (text.length > MAX_WRITE) throw Bad("At most $MAX_WRITE characters are written at once.")
        if (file == root || Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !isFile(file)) throw Bad("That is not a file.")
        Files.createDirectories(file.parent)
        val options = setOf(
            StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS,
        )
        Files.newByteChannel(file, options).use { channel ->
            val bytes = ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8))
            while (bytes.hasRemaining()) channel.write(bytes)
        }
        return ApiResult.Ok()
    }

    /** A file, a link (not what it points to) or an empty folder. The answer is whether there was anything. */
    private fun delete(root: Path, target: Path): ApiResult {
        if (target == root) throw Bad("The project's own folder cannot be deleted.")
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return ApiResult.Ok(false)
        if (isFolder(target) && Files.newDirectoryStream(target).use { it.iterator().hasNext() }) {
            throw Bad("Only an empty folder can be deleted.")
        }
        Files.delete(target)
        return ApiResult.Ok(true)
    }
}
