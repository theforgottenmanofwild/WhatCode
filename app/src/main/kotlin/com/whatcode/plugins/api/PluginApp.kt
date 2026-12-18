package com.whatcode.plugins.api

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest
import com.whatcode.remote.SecretLock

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

    /** The folder of the open project, or null when none is open or its files are not reached from here (Termux, a server). */
    fun projectFolder(reply: (String?) -> Unit) = reply(null)

    /** Runs [work] on the screen's thread with what moves around the editor, or with null when there is no screen with an editor. */
    fun navigate(work: (NavigateSurface?) -> Unit) = work(null)

    /** The app's settings, or null when they cannot be reached. */
    fun appSettings(): AppSettingsStore? = null

    /** Runs [work] on the screen's thread with the clipboard, or with null when there is no screen. */
    fun clipboard(work: (ClipboardSurface?) -> Unit) = work(null)

    /** Runs git for the folder of the open project, or null when git cannot be reached from here. */
    fun git(): GitSurface? = null

    /** Runs programs in the terminal environment, or null when there is none. */
    fun terminal(): TerminalSurface? = null

    /** Locks the secrets of plugins, or null when they cannot be kept. */
    fun secretLock(): SecretLock? = null

    /** Shows the notifications of plugins, or null when they cannot be shown. */
    fun notifications(): NotifySurface? = null

    /** Shows [dialog] under the plugin's name. [reply] gets the person's answer, or an error when there is no screen. */
    fun dialog(plugin: PluginManifest, dialog: PluginDialog, reply: (ApiResult) -> Unit) =
        reply(ApiResult.Err(ApiError.UNAVAILABLE, "There is no screen to show that on."))

    /** Asks the person to approve a risky permission on its first use: true, false, or null when nobody could be asked. */
    fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit)
}
