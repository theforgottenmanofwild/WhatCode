package com.whatcode.plugins.api

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest

/** The file in the editor, as `whatcode.editor.getActiveFile` gives it. [text] is null when it is too long to hand over. */
class ActiveFile(
    val name: String,
    val path: String?,
    val language: String,
    val text: String?,
    val modified: Boolean,
    val length: Int,
    val id: Long = 0,
    val version: Long = 0,
) {
    companion object {
        /** The most characters of a file that are handed to a plugin. */
        const val MAX_CHARS = 2_000_000
    }
}

/**
 * What the plugins need from the app. All are asked from a plugin's thread and answer on any thread, and all must
 * answer exactly once. No Android here.
 */
interface PluginApp {
    /** Null when there is no file to give. */
    fun activeFile(reply: (ActiveFile?) -> Unit)

    /** Runs [work] on the screen's thread with the open files, or with null when there is no screen with an editor. */
    fun editor(work: (EditorSurface?) -> Unit) = work(null)

    /** The app's settings, or null when they cannot be reached. */
    fun appSettings(): AppSettingsStore? = null

    /** Asks the person to approve a risky permission on its first use: true, false, or null when nobody could be asked. */
    fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit)
}
