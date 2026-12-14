package com.whatcode.plugins.runtime

import com.whatcode.plugins.InstalledPlugin

/**
 * The order in which plugins are asked before an action: the one installed first is asked first, and an update keeps a
 * plugin's place. So the last word is with the one installed last. No Android here (unit tested).
 */
object HookOrder {

    fun sort(plugins: List<InstalledPlugin>): List<InstalledPlugin> = plugins.sortedWith(
        compareBy({ it.state.installedAt }, { it.manifest.name.lowercase() }, { it.manifest.id }),
    )

    /** The installed plugins that may step into [hook], whether or not they are running now, in order. */
    fun of(plugins: List<InstalledPlugin>, hook: Hook): List<InstalledPlugin> = sort(plugins).filter { p ->
        val declared = p.manifest.permission(hook.permission)
        declared != null && p.state.enabled && com.whatcode.plugins.PermissionGate.granted(p, declared)
    }
}
