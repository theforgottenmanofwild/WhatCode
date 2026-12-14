package com.whatcode.plugins.runtime

import com.whatcode.plugins.Activation
import com.whatcode.plugins.PluginManifest
import com.whatcode.search.PathFilter
import com.whatcode.search.PathFilterException

/** Which of a plugin's activation events a happening in the app matches. No Android here (unit tested). */
object ActivationMatch {

    fun startup(manifest: PluginManifest): Boolean = Activation.Startup in manifest.activation

    fun command(manifest: PluginManifest, id: String): Boolean = manifest.activation.any { it is Activation.Command && it.id == id }

    /** A file that came on screen: [path] is its path or, when it has none, its name. */
    fun file(manifest: PluginManifest, path: String, language: String): Boolean = manifest.activation.any {
        when (it) {
            is Activation.Language -> it.id == language.lowercase()
            is Activation.FilePattern -> matches(it.glob, path)
            else -> false
        }
    }

    private fun matches(glob: String, path: String): Boolean = try {
        val filter = PathFilter.parse(glob, "")
        !filter.isEmpty && filter.allowsFile(path.trimStart('/'))
    } catch (e: PathFilterException) {
        false
    }
}
