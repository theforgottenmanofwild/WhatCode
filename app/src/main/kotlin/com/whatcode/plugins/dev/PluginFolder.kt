package com.whatcode.plugins.dev

import com.whatcode.plugins.PluginManifestFile
import com.whatcode.plugins.PluginZip
import com.whatcode.plugins.ReadPackage
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Reads a plugin straight from a folder, for a developer who is writing it. The folder is read as a zip of it would be:
 * the same limits on the number of files and their sizes (by what is actually read), the same check of `plugin.json`
 * and of the main file, and nothing is written anywhere. What is not part of a plugin is left out: names that start
 * with a dot (such as `.git`) and `node_modules`. A link to something else is not followed, so a folder cannot be made
 * to hand over files from elsewhere. `plugin.json` has to be in the folder itself. No Android here (unit tested).
 */
object PluginFolder {

    private const val MAX_DEPTH = 12
    private const val MAX_NAME = 200

    /** Whether the file at [relative] (a path inside the plugin's folder, with slashes) is left out when the folder is read. */
    fun ignored(relative: String): Boolean = relative.split('/').any { it.startsWith(".") || it == "node_modules" }

    fun read(folder: File): ReadPackage = try {
        if (!folder.isDirectory) throw PluginZip.Bad("There is no folder at ${folder.path}.")
        if (!File(folder, PluginManifestFile.NAME).isFile) throw PluginZip.Bad("There is no ${PluginManifestFile.NAME} in this folder.")
        ReadPackage(PluginZip.packOf(collect(folder)))
    } catch (e: PluginZip.Bad) {
        ReadPackage(null, e.message)
    } catch (e: IOException) {
        ReadPackage(null, "The folder could not be read: ${e.message ?: e.javaClass.simpleName}")
    } catch (e: SecurityException) {
        ReadPackage(null, "The folder could not be read: the app may not open it.")
    }

    private fun collect(folder: File): LinkedHashMap<String, ByteArray> {
        val files = LinkedHashMap<String, ByteArray>()
        var total = 0L
        fun walk(dir: File, prefix: String, depth: Int) {
            if (depth > MAX_DEPTH) throw PluginZip.Bad("The folder holds folders nested more than $MAX_DEPTH deep.")
            // Sorted, so that what is read does not depend on the order the device lists a folder in.
            val entries = dir.listFiles()?.sortedBy { it.name } ?: throw IOException("${dir.name} cannot be listed")
            for (entry in entries) {
                val path = prefix + entry.name
                if (ignored(path) || Files.isSymbolicLink(entry.toPath())) continue
                if (entry.isDirectory) {
                    walk(entry, "$path/", depth + 1)
                    continue
                }
                if (!Files.isRegularFile(entry.toPath(), LinkOption.NOFOLLOW_LINKS)) continue
                if (files.size >= PluginZip.MAX_FILES) {
                    throw PluginZip.Bad("The folder holds more than ${PluginZip.MAX_FILES} files. Keep what is not part of the plugin out of it.")
                }
                if (path.length > MAX_NAME) throw PluginZip.Bad("A file name in the folder is longer than $MAX_NAME characters.")
                // The size is looked at before the file is read, so that a huge file is never loaded.
                if (entry.length() > PluginZip.MAX_FILE_BYTES) throw PluginZip.Bad("\"$path\" is larger than ${PluginZip.MAX_FILE_BYTES / (1024 * 1024)} MB.")
                val bytes = entry.readBytes()
                total += bytes.size
                if (total > PluginZip.MAX_TOTAL_BYTES) {
                    throw PluginZip.Bad("The folder holds more than ${PluginZip.MAX_TOTAL_BYTES / (1024 * 1024)} MB of files. Keep what is not part of the plugin out of it.")
                }
                files[path] = bytes
            }
        }
        walk(folder, "", 0)
        return files
    }
}
