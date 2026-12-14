package com.whatcode.plugins.web

import com.whatcode.plugins.PermissionCatalog
import com.whatcode.plugins.PermissionMode
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.reviewLines

/**
 * Whether a new version asks for more than the one the person approved. It does when it has a permission the old one
 * did not, a wider scope, a permission that can no longer be switched off or is newly marked risky, or declares another
 * command that would run a program. Fewer or the same asks for nothing new. No Android here (unit tested).
 */
object UpdateRules {

    fun asksForMore(old: PluginManifest, new: PluginManifest): Boolean {
        for (p in new.permissions) {
            val before = old.permission(p.name) ?: return true
            if (p.mode == PermissionMode.STRICT && before.mode == PermissionMode.SLACK) return true
            if (p.risky && !before.risky) return true
            if (p.scope.any { !PermissionCatalog.covers(p.def, before.scope, it) }) return true
        }
        return !programs(old).containsAll(programs(new))
    }

    private fun programs(m: PluginManifest): Set<String> =
        m.contributes.reviewLines().filter { it.strong }.flatMap { line -> line.details.map { "${line.title}\n$it" } }.toSet()
}
