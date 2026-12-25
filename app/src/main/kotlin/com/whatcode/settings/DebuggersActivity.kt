package com.whatcode.settings

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.ErrorLog
import com.whatcode.debug.DebugAdapter
import com.whatcode.debug.DebugHost
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.SettingsPage

/** Settings > Runtime and tools > Debuggers: what each debugger downloads, whether it is installed, and install and uninstall. */
class DebuggersActivity : SettingsPage("Debuggers") {

    private val host by lazy { DebugHost(this) }

    /** What is known of each debugger; none yet means it has not been looked for. */
    private val installed = HashMap<DebugAdapter, Boolean>()

    /** The debugger being worked on, and what is being done. */
    private var busy: Pair<DebugAdapter, String>? = null
    private var problem: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        TerminalHub.init(this)
        super.onCreate(savedInstanceState)
    }

    override fun onStart() {
        super.onStart()
        installed.clear()
        render()
        if (TerminalHub.settings.enabled && busy == null) look()
    }

    override fun render() {
        content.removeAllViews()
        content.addView(
            muted(
                "Set breakpoints by tapping a line number in a Python or JavaScript file, then choose " +
                    "Debug this file. A debugger is downloaded only when you tap Install.",
            ),
        )
        if (!TerminalHub.settings.enabled) {
            content.addView(muted("Debuggers run in the terminal's environment, which is switched off."))
            action("Terminal settings") { startActivity(Intent(this, TerminalActivity::class.java)) }
            advanced()
            return
        }
        for (adapter in DebugAdapter.values()) {
            content.addView(sectionTitle(adapter.label.uppercase()))
            content.addView(muted("Downloads ${adapter.download}."))
            val working = busy
            val there = installed[adapter]
            content.addView(
                muted(
                    when {
                        working?.first == adapter -> working.second
                        there == null -> "Looking for it…"
                        there -> "Installed"
                        else -> "Not installed"
                    },
                ),
            )
            if (working != null || there == null) continue
            if (there) action("Uninstall") { change(adapter, "Uninstalling…", adapter.removeScript()) }
            else action("Install") { change(adapter, "Installing… this can take a few minutes.", null) }
        }
        problem?.let { content.addView(muted(it).apply { setTextIsSelectable(true) }) }
        advanced()
    }

    private fun advanced() {
        content.addView(sectionTitle("ADVANCED DEBUGGING"))
        tweakRows(Tweaks.Group.DEBUG)
        content.addView(sectionTitle("ADVANCED TASKS"))
        tweakRows(Tweaks.Group.TASKS)
        defaultsSection(
            "Put the advanced debugging and task choices back to how they were? Installed debuggers stay.",
            "Debugging and task choices returned to default",
        ) { TweakSettings(this).reset(Tweaks.Group.DEBUG, Tweaks.Group.TASKS) }
    }

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    private fun look() = background("Looking for a debugger") {
        for (adapter in DebugAdapter.values()) {
            val there = host.installed(adapter)
            show { installed[adapter] = there }
        }
    }

    /** Installs [adapter] when [removal] is null, else runs that script to remove it. */
    private fun change(adapter: DebugAdapter, doing: String, removal: String?) {
        if (busy != null) return
        busy = adapter to doing
        problem = null
        render()
        background("Changing a debugger") {
            val (code, log) =
                if (removal == null) host.install(adapter) { } else host.run("Uninstall " + adapter.label, removal)
            val there = host.installed(adapter)
            show {
                busy = null
                installed[adapter] = there
                if (code != 0) problem = "It did not work.\n" + log.takeLast(1500)
            }
        }
    }

    private fun show(update: () -> Unit) = runOnUiThread {
        if (isDestroyed) return@runOnUiThread
        update()
        render()
    }

    private fun background(what: String, work: () -> Unit) {
        Thread({
            try {
                work()
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, what, e)
                show {
                    busy = null
                    problem = "$what failed: ${e.message}"
                }
            }
        }, "debuggers").apply { isDaemon = true }.start()
    }
}
