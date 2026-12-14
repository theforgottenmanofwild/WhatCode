package com.whatcode.plugins.registry

import com.whatcode.plugins.PluginReview
import com.whatcode.plugins.web.GitHubRepo

/** One permission of a plugin as a registry lists it: a summary for choosing; the review before installing is the real one. */
data class RegistryPermission(val name: String, val scope: List<String>, val strong: Boolean, val optional: Boolean)

/** One line of what a plugin asks for, in words. */
data class PermissionLine(val text: String, val strong: Boolean)

/** A plugin as a registry lists it. Everything in it comes from outside and was checked when it was read. */
data class RegistryEntry(
    val id: String,
    val repo: GitHubRepo,
    val name: String,
    val description: String,
    val author: String,
    val tags: List<String>,
    /** The version in its plugin.json. */
    val version: String,
    /** The tag of the newest version that an install takes, or null when the repository has no versions. */
    val tag: String?,
    val permissions: List<RegistryPermission>,
    /** Installing builds the plugin on the device from its source. */
    val builds: Boolean,
    /** The repository could not be read at the last check, so this is what was known before. */
    val stale: Boolean,
) {
    // A plugin that is built on the device runs commands, whether it declares the permission or not.
    private val buildAdds: Boolean get() = builds && permissions.none { it.name == "terminal.run" }

    val permissionCount: Int get() = permissions.size + if (buildAdds) 1 else 0
    val strongCount: Int get() = permissions.count { it.strong } + if (buildAdds) 1 else 0

    /** The same sentence the review of the plugin starts with. */
    fun permissionSummary(): String = PluginReview.summaryOf(permissionCount, strongCount)

    /** What it asks for, with the strong ones first. [titles] are the registry's names for permissions. */
    fun permissionLines(titles: Map<String, String>): List<PermissionLine> {
        val lines = permissions.map { p ->
            val title = titles[p.name] ?: p.name
            PermissionLine(if (p.scope.isEmpty()) title else "$title: ${p.scope.joinToString(", ")}", p.strong)
        }.toMutableList()
        if (buildAdds) lines += PermissionLine("${titles["terminal.run"] ?: "Run commands"}: to build it from its source", true)
        return lines.sortedBy { if (it.strong) 0 else 1 }
    }

    /** The author and the version, for the line under the name. */
    fun byline(): String = listOfNotNull(author.ifEmpty { null }, "version $version").joinToString(" · ")
}

/** A release or tag of a plugin's repository, as its registry lists them. */
data class RegistryVersion(val tag: String, val release: Boolean, val prerelease: Boolean, val date: String?) {

    /** The words after the tag in a list: whether it is the newest, a pre-release or a tag without a release, and the date. */
    fun marks(newest: String?): List<String> =
        listOfNotNull("newest".takeIf { tag == newest }, "pre-release".takeIf { prerelease }, "tag".takeIf { !release }, date)
}

/** The file of the entries that start with [first] (the id of its first plugin) and hold [count] of them. */
data class EntryFile(val file: String, val first: String, val count: Int)

/**
 * The top-level file of a registry, the only one that is always read: where each plugin's entry is, and which files
 * the words of a search are in.
 */
class RegistryIndex(
    val count: Int,
    /** In the order of their first ids. */
    val entryFiles: List<EntryFile>,
    /** The first characters of a word -> the files that hold the words that start with them. */
    val searchFiles: Map<String, List<String>>,
    /** The registry's names for permissions, by permission name. */
    val permissionTitles: Map<String, String>,
    /** The folder of the files with the versions of one plugin each, ending in a slash. */
    val versionsFolder: String,
) {
    /** The entry file that holds [id] if the registry lists it: the last one that starts at or before it. */
    fun fileFor(id: String): EntryFile? {
        var low = 0
        var high = entryFiles.size - 1
        var found: EntryFile? = null
        while (low <= high) {
            val middle = (low + high) / 2
            if (entryFiles[middle].first <= id) {
                found = entryFiles[middle]
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return found
    }
}

/** What a search found: [truncated] is true when there was more than is listed, so that more words narrow it. */
class RegistryResults(val entries: List<RegistryEntry>, val truncated: Boolean, val permissionTitles: Map<String, String>) {
    companion object {
        val EMPTY = RegistryResults(emptyList(), false, emptyMap())
    }
}
