package com.whatcode.plugins.dev

import com.whatcode.plugins.InstalledPlugin
import com.whatcode.plugins.PluginOrigin
import com.whatcode.plugins.PluginPackage
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.StageResult
import com.whatcode.plugins.runtime.LogLevel
import com.whatcode.plugins.web.UpdateRules
import java.io.File

/**
 * Developer mode: a plugin that is loaded straight from a folder, and read again when a file in it is saved. Loading
 * goes through the same staging and review as any install, so what the plugin asks for is read before anything runs.
 * A reload is an update of the same version: one that asks for nothing more than was approved is put in place at once;
 * one that asks for more waits for the person's review while the version that was approved goes on running, exactly as
 * an update from the web does. A reload never runs a build: the folder's own files are what is loaded. No Android here
 * (unit tested).
 */
object PluginDev {

    /** What reading a folder again came to. */
    sealed class Reload {
        /** The files were put in place; [plugin] is what runs now. */
        class Done(val plugin: InstalledPlugin) : Reload()

        /** Nothing in the folder differs from what runs. */
        object Unchanged : Reload()

        /** The manifest now asks for more than was approved, so the new files wait for a review; the old ones go on running. */
        class Waiting(val version: String) : Reload()

        /** The folder could not be loaded; the plugin that runs is left as it was. */
        class Failed(val message: String) : Reload()
    }

    /** What a reload says in the plugin's log, or null when nothing happened that is worth a line. */
    fun logLine(reload: Reload): Pair<LogLevel, String>? = when (reload) {
        is Reload.Done -> LogLevel.INFO to "Loaded again from the folder, version ${reload.plugin.manifest.version}."
        is Reload.Unchanged -> null
        is Reload.Waiting ->
            LogLevel.WARN to "The files in the folder ask for more than you approved. They wait for your review on the plugin's page; " +
                "the version you approved goes on running."
        is Reload.Failed -> LogLevel.ERROR to "The folder was not loaded again: ${reload.message} The plugin goes on as it was."
    }

    /** Reads the folder and stages it for the review; nothing is installed. */
    fun link(store: PluginStore, folder: File): StageResult {
        val read = PluginFolder.read(folder)
        val pack = read.pack ?: return StageResult(null, read.error)
        return store.stagePack(pack, PluginOrigin(dev = folder.absoluteFile.normalize().path))
    }

    /** Reads the folder of the developer plugin [id] again. */
    fun reload(store: PluginStore, id: String): Reload {
        val plugin = store.get(id) ?: return Reload.Failed("The plugin is not installed.")
        val origin = plugin.state.origin
        val folder = origin?.dev ?: return Reload.Failed("This plugin was not loaded from a folder.")
        val read = PluginFolder.read(File(folder))
        val pack = read.pack ?: return Reload.Failed(read.error ?: "The folder could not be read.")
        if (pack.manifest.id != id) {
            return Reload.Failed("The folder now holds ${pack.manifest.id}, not $id. Load it as a new plugin, or put the id back.")
        }
        if (sameFiles(pack, plugin.dir)) {
            // A held update that the folder no longer asks for has nothing left to wait for.
            if (store.pending(id) != null) store.dropPending(id)
            return Reload.Unchanged
        }
        val staged = store.stagePack(pack, origin).staged ?: return Reload.Failed("The new files could not be kept.")
        if (UpdateRules.asksForMore(plugin.manifest, staged.manifest)) {
            if (!store.hold(staged.token)) {
                store.discard(staged.token)
                return Reload.Failed("The new files could not be kept for the review.")
            }
            return Reload.Waiting(staged.manifest.version)
        }
        val now = store.commit(staged.token, plugin.state.slackOff) ?: return Reload.Failed("The new files could not be put in place.")
        return Reload.Done(now)
    }

    /** The ids of the developer plugins whose folder holds the file at [saved], so a save in the editor can reload them. */
    fun affected(plugins: List<InstalledPlugin>, saved: String): List<String> {
        val file = File(saved).absoluteFile.normalize().path
        return plugins.mapNotNull { p ->
            val folder = p.state.origin?.dev ?: return@mapNotNull null
            val root = File(folder).absoluteFile.normalize().path.trimEnd('/')
            val inside = file.startsWith("$root/") && !PluginFolder.ignored(file.removePrefix("$root/"))
            p.manifest.id.takeIf { inside }
        }
    }

    /** Whether the files of [pack] are exactly the files in [dir], byte for byte. */
    private fun sameFiles(pack: PluginPackage, dir: File): Boolean {
        val have = dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).invariantSeparatorsPath to it }
        if (have.keys != pack.files.keys) return false
        return pack.files.all { (path, bytes) -> have.getValue(path).readBytes().contentEquals(bytes) }
    }
}
