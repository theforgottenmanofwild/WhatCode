package com.whatcode.debug

import com.whatcode.settings.Tweaks
import com.whatcode.settings.TweakSettings
import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.editor.BreakpointGutter
import com.whatcode.editor.CodeEditText
import com.whatcode.ui.AppTheme
import java.io.File

/** The screen's side of debugging: breakpoints of the file shown, starting and ending a session, and its strip. */
class DebugController(
    private val activity: Activity,
    private val host: Host,
) {
    interface Host {
        fun editor(): CodeEditText

        /** The path of the file on screen, or null when it has none the terminal can reach. */
        fun path(): String?

        /** The open folder, or null. */
        fun folder(): String?

        /** Saves the file and makes sure the terminal is on, then does [then]. */
        fun whenReady(then: () -> Unit)

        /** Shows [line] of the file at [path]. */
        fun show(path: String, line: Int)
    }

    /** A menu entry, which the command palette lists too. */
    class Entry(val id: String, val title: String, val run: () -> Unit)

    private val prefs = activity.getSharedPreferences("debug", Context.MODE_PRIVATE)
    private val breakpoints = Breakpoints.read(prefs.getString(KEY, "") ?: "")
    private val main = Handler(Looper.getMainLooper())
    private val debugHost by lazy { DebugHost(activity) }
    private val watches = ArrayList<String>()
    private val printed = StringBuilder()

    private var session: DapSession? = null
    private var adapter: DebugHost.Adapter? = null
    private var starting = false
    private var shownAt: DapFrame? = null

    private val bar by lazy { DebugBar(activity, { session }, { details.show() }, { stop() }) }
    private val details: DebugDetails by lazy {
        DebugDetails(activity, { session }, watches, { synchronized(printed) { printed.toString() } }) { openFrame() }
    }

    /** Goes to the stack level chosen in the details box. */
    private fun openFrame() {
        details.dismiss()
        shownAt = null
        refresh()
    }

    /** The strip to put under the editor. */
    val view: View get() = bar.view

    /** Puts the breakpoints of the file now on screen on it; call after the text was replaced. */
    fun fileShown() {
        val editor = host.editor()
        val path = host.path()
        val debuggable = path != null && DebugAdapter.forFile(path) != null
        editor.breakpoints.lines = if (debuggable) breakpoints.lines(path!!) else emptyList()
        editor.breakpoints.onTap = if (debuggable) ({ line -> toggle(path!!, line) }) else null
        editor.breakpoints.onMoved = if (debuggable) ({ lines -> keep(path!!, lines) }) else null
        val at = session?.frame
        editor.breakpoints.stopped = if (at != null && at.path == path) at.line else 0
    }

    private fun toggle(path: String, line: Int) {
        breakpoints.toggle(path, line)
        host.editor().breakpoints.lines = breakpoints.lines(path)
        keep(path, breakpoints.lines(path))
    }

    private fun keep(path: String, lines: List<Int>) {
        breakpoints.set(path, lines)
        prefs.edit().putString(KEY, breakpoints.write()).apply()
        session?.breakpointsChanged(path, breakpoints.lines(path))
    }

    fun entries(): List<Entry> {
        val path = host.path()
        val debuggable = path != null && DebugAdapter.forFile(path) != null
        return buildList {
            if (session != null) {
                add(Entry("debug.details", "Debugging details") { details.show() })
                add(Entry("debug.stop", "Stop debugging") { stop() })
                if (session?.status == DapSession.Status.STOPPED) {
                    add(Entry("debug.continue", "Continue debugging") { session?.resume() })
                    add(Entry("debug.over", "Step over") { session?.stepOver() })
                    add(Entry("debug.into", "Step into") { session?.stepInto() })
                    add(Entry("debug.out", "Step out of this function") { session?.stepOut() })
                }
            } else if (debuggable) {
                add(Entry("debug.start", "Debug this file") { start() })
            }
            if (debuggable) {
                add(Entry("debug.breakpoint", "Toggle breakpoint on this line") {
                    val editor = host.editor()
                    toggle(path!!, BreakpointGutter.lineAt(editor.text, editor.selectionStart))
                })
            }
        }
    }

    private fun start() {
        val path = host.path() ?: return
        val kind = DebugAdapter.forFile(path) ?: return
        if (starting || session != null) return
        host.whenReady {
            val root = host.folder()?.trimEnd('/')
            val folder = if (root != null && path.startsWith("$root/")) root else File(path).parent ?: "/"
            starting = true
            toast("Starting the ${kind.label}\u2026")
            background("Starting a debugger") {
                if (debugHost.installed(kind)) launch(kind, path, folder)
                else main.post {
                    starting = false
                    askInstall(kind)
                }
            }
        }
    }

    private fun askInstall(kind: DebugAdapter) {
        if (activity.isDestroyed) return
        AppTheme.dialogBuilder(activity)
            .setTitle("Install the ${kind.label}?")
            .setMessage("It downloads ${kind.download} to this phone, and the program it runs on if that is missing.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Install") { _, _ -> install(kind) }
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun install(kind: DebugAdapter) {
        starting = true
        val box = AppTheme.dialogBuilder(activity)
            .setTitle("Installing the ${kind.label}")
            .setMessage("This can take a few minutes\u2026")
            .setPositiveButton("Hide", null)
            .show().also { AppTheme.styleDialog(it, activity) }
        background("Installing a debugger") {
            val (code, log) = debugHost.install(kind) { }
            main.post {
                starting = false
                if (box.isShowing) box.dismiss()
                if (activity.isDestroyed) return@post
                if (code == 0) {
                    toast("Installed. Choose Debug this file again.")
                } else {
                    AppTheme.dialogBuilder(activity)
                        .setTitle("It could not be installed")
                        .setMessage(log.takeLast(1500))
                        .setPositiveButton("Close", null)
                        .show().also { AppTheme.styleDialog(it, activity) }
                }
            }
        }
    }

    /** Called on a background thread. */
    private fun launch(kind: DebugAdapter, path: String, folder: String) {
        val running = debugHost.start(kind, folder)
        lateinit var made: DapSession
        val saved = TweakSettings(activity)
        val outputKept = saved[Tweaks.DEBUG_CONSOLE]
        made = DapSession(running.connect, kind.launch(path, folder), { breakpoints.all().filterKeys { DebugAdapter.forFile(it) == kind } }, object : DapSession.Listener {
            override fun changed() {
                main.post { if (session === made) refresh() }
            }

            override fun output(text: String) {
                synchronized(printed) {
                    printed.append(text)
                    if (printed.length > outputKept) printed.delete(0, printed.length - outputKept)
                }
                main.post { if (session === made && details.showing && made.status != DapSession.Status.STOPPED) details.render() }
            }
        }, kind.exceptionFilters(saved[Tweaks.DEBUG_BREAK]), saved[Tweaks.DEBUG_FRAMES])
        main.post {
            starting = false
            if (activity.isDestroyed) {
                running.close()
                return@post
            }
            synchronized(printed) { printed.setLength(0) }
            session = made
            adapter = running
            shownAt = null
            refresh()
            background("Debugging") { made.start() }
        }
    }

    private fun refresh() {
        val now = session ?: return
        bar.render(now)
        val at = now.frame
        if (at == null) {
            if (now.status != DapSession.Status.STOPPED) {
                host.editor().breakpoints.stopped = 0
                shownAt = null
            }
        } else if (at != shownAt) {
            shownAt = at
            val path = at.path
            if (path != null && File(path).canRead()) host.show(path, at.line)
            host.editor().breakpoints.stopped = if (path == host.path()) at.line else 0
        }
        if (details.showing) details.render()
        if (now.status == DapSession.Status.ENDED) {
            val why = now.failure
            close()
            toast(if (why != null) "Debugging failed: $why" else "Debugging ended")
        }
    }

    fun stop() {
        session?.stop()
        close()
    }

    private fun close() {
        session = null
        val running = adapter
        adapter = null
        // Closing talks to the server, so it is not done on the main thread.
        if (running != null) Thread { runCatching { running.close() } }.start()
        details.dismiss()
        bar.render(null)
        host.editor().breakpoints.stopped = 0
        shownAt = null
    }

    private fun background(what: String, work: () -> Unit) {
        Thread({
            try {
                work()
            } catch (e: Exception) {
                ErrorLog.log(activity, what, e)
                main.post {
                    starting = false
                    if (session != null) stop()
                    toast("$what failed: ${e.message}")
                }
            }
        }, "debug").apply { isDaemon = true }.start()
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val KEY = "breakpoints"
    }
}
