package com.whatcode.plugins

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.whatcode.plugins.runtime.PluginRunner
import com.whatcode.plugins.ui.PluginSurfaces
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps the screen with the editor up to date with the plugins: [draw] when what running plugins show changes, and
 * [contributed] when what installed plugins add by declaring it does. Both run on the screen's thread; many changes in
 * a row are drawn once. [marked] draws again what they put on the open files.
 */
class PluginShell(
    private val runner: PluginRunner,
    private val draw: (PluginSurfaces) -> Unit,
    private val contributed: () -> Unit,
    private val marked: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val queued = AtomicBoolean()
    private var running = false

    private val surfacesChanged: () -> Unit = {
        if (queued.compareAndSet(false, true)) {
            handler.post {
                queued.set(false)
                if (running) draw(runner.surfaces)
            }
        }
    }
    private val marksQueued = AtomicBoolean()
    private val marksChanged: () -> Unit = {
        if (marksQueued.compareAndSet(false, true)) {
            handler.post {
                marksQueued.set(false)
                if (running) marked()
            }
        }
    }
    private val contributionsChanged: () -> Unit = { handler.post { if (running) contributed() } }

    fun start() {
        if (running) return
        running = true
        runner.surfaces.listen(surfacesChanged)
        PluginContributions.listen(contributionsChanged)
        runner.decorations.onChange = marksChanged
        marked()
        draw(runner.surfaces)
        contributed()
    }

    fun stop() {
        if (!running) return
        running = false
        runner.surfaces.unlisten(surfacesChanged)
        PluginContributions.forget(contributionsChanged)
        // A screen built in this one's place may already listen.
        if (runner.decorations.onChange === marksChanged) runner.decorations.onChange = null
    }
}

/** The first-use question for something a plugin declares rather than calls: a task or a language server. */
object PluginApprovals {

    /** Runs [then] if [permission] of [plugin] is in force, after asking the person when it is its first use. */
    fun ask(activity: Activity, bridge: PluginScreenBridge, plugin: String, permission: String, then: () -> Unit) {
        val store = PluginHub.store(activity)
        val installed = store.get(plugin) ?: return
        when (val gate = PermissionGate.check(installed, permission)) {
            Gate.Allowed -> then()
            is Gate.Denied -> Toast.makeText(activity, gate.message, Toast.LENGTH_LONG).show()
            is Gate.NeedsApproval -> bridge.askFirstUse(installed.manifest, gate.permission) { allowed ->
                if (allowed == true && store.approveFirstUse(plugin, permission)) {
                    PluginHub.runner(activity).sync()
                    then()
                }
            }
        }
    }
}
