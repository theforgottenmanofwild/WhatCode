package com.whatcode.plugins

import android.content.Context
import com.whatcode.lsp.LspCatalog
import com.whatcode.ui.AccentRegistry
import java.util.concurrent.CopyOnWriteArrayList

/**
 * What the installed plugins add by declaring it (see [ContributionSet]), kept for the whole process and put where the
 * rest of the app looks: the accents of Settings > Appearance, and the catalog of language servers. Snippets and tasks
 * are read from [current] by the editor and the Run panel. It is read again each time the plugins are (the runner calls
 * [refresh] from `sync`), and a listener hears of a change only when something in the set is different.
 */
object PluginContributions {

    @Volatile
    var current: ContributionSet = ContributionSet.EMPTY
        private set

    @Volatile
    private var loaded = false
    private var fingerprint = ""
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** Reads the installed plugins once per process, so a screen that is the first to be built already has the accents of plugins. */
    fun ensureLoaded(context: Context) {
        if (!loaded) reload(context)
    }

    fun reload(context: Context) = refresh(PluginHub.store(context).list())

    fun refresh(plugins: List<InstalledPlugin>) {
        val set = ContributionSets.build(plugins)
        val now = set.fingerprint()
        val changed: Boolean
        synchronized(this) {
            changed = !loaded || now != fingerprint
            loaded = true
            fingerprint = now
            current = set
        }
        if (!changed) return
        AccentRegistry.setExtra(set.themes.map { it.accent }, set.themes.associate { it.accent.key to it.syntax })
        LspCatalog.setPluginServers(set.approvedServers().map { it.def() })
        listeners.forEach { it() }
    }

    fun listen(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun forget(listener: () -> Unit) {
        listeners.remove(listener)
    }
}
