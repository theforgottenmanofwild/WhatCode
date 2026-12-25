package com.whatcode.settings

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.whatcode.run.runStore
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.terminal.CheckOutcome
import com.whatcode.terminal.TermuxChecks
import com.whatcode.terminal.TermuxProblem
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.TerminalSetup
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Terminal: what the setup found and decided, and every choice about the terminal. */
class TerminalActivity : SettingsPage("Terminal") {

    private lateinit var settings: TerminalSettings
    private lateinit var setup: TerminalSetup

    /** What the last check found; null while one is running. */
    private class Status(
        val version: String?, val permission: Boolean, val outcome: CheckOutcome?, val running: String?, val shipped: String,
    )

    private var status: Status? = null
    private var checking = false
    private var busyWith: String? = null

    override fun onPrepare() {
        TerminalHub.init(this)
        settings = TerminalHub.settings
        setup = TerminalSetup(this)
    }

    override fun onResume() {
        super.onResume()
        setup.onResume()
        check()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        setup.onPermissionResult(requestCode)
        check()
    }

    private fun check() {
        if (checking) return
        checking = true
        status = null
        render()
        val bridge = TerminalHub.bridge
        Thread {
            val version = bridge.version()
            val permission = bridge.permissionGranted()
            val outcome = if (version != null && permission) runCatching { TermuxChecks.run(bridge) }.getOrNull() else null
            val found = Status(version, permission, outcome, TerminalHub.runningVersion(), TerminalHub.shippedVersion())
            runOnUiThread {
                checking = false
                status = found
                if (!isDestroyed) render()
            }
        }.start()
    }

    private fun add(label: String, onClick: () -> Unit) {
        content.addView(
            wide(label) {
                cancelReset()
                onClick()
            }.also { row -> lockedBecause?.let { disableRow(row, it) } },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
    }

    override fun render() {
        content.removeAllViews()
        lockedBecause = null

        content.addView(sectionTitle("TERMINAL"))
        switchRow("Terminal", settings.enabled, note = "Off hides the Terminal menu entry and the editor's button, and stops the server.") {
            settings.enabled = it
            if (!it) TerminalHub.stopServer { check() }
            render()
        }
        lockedBecause = "Turn on Terminal first.".takeUnless { settings.enabled }
        content.addView(muted("Terminal backend"))
        choices(TerminalSettings.Backend.values().toList(), settings.backend, { it.label }) { picked ->
            if (picked != settings.backend) {
                busyWith = "Switching backend…"
                render()
                TerminalHub.switchBackend(picked) {
                    busyWith = null
                    check()
                }
            }
        }
        if (settings.ask == TerminalSettings.Ask.NEVER) {
            add("Ask me again") {
                settings.askAgain()
                toast("The question is asked at the next start")
                render()
            }
        }

        renderStatus()
        if (settings.backend == TerminalSettings.Backend.BUILTIN) {
            add("Environment check") { startActivity(android.content.Intent(this, EnvCheckActivity::class.java)) }
        }

        content.addView(sectionTitle("SESSIONS"))
        numberRow(
            "Keep sessions after closing the app", settings.keepSeconds, TerminalSettings.KEEP_PRESETS,
            TerminalSettings.KEEP_RANGE.first, TerminalSettings.KEEP_RANGE.last, TerminalSettings::keepLabel,
            note = "A custom time is typed in seconds; 0 never ends them.",
        ) {
            settings.keepSeconds = it
            TerminalHub.applyKeep()
        }
        switchRow(
            "Keep running in the background", settings.keepAlive,
            note = "While a session, a server or a job runs and you leave the app, a notification keeps it alive.",
        ) {
            settings.keepAlive = it
            if (it && android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
        }
        add("Close all sessions") {
            AppTheme.dialogBuilder(this)
                .setTitle("Close all sessions?")
                .setMessage("Every shell and the programs running in it are ended.")
                .setPositiveButton("Close all") { _, _ -> TerminalHub.closeAllSessions { toast("All sessions closed") } }
                .setNegativeButton("Cancel", null)
                .show().also { AppTheme.styleDialog(it, this) }
        }

        content.addView(sectionTitle("SHELL AND FOLDER"))
        content.addView(muted("Shell (applies to new tabs)"))
        add((if (settings.shell.isEmpty()) "✓  " else "     ") + "Default") {
            settings.shell = ""
            render()
        }
        add(if (settings.shell.isEmpty()) "     A path…" else "✓  ${settings.shell}") { askShell() }
        content.addView(muted("A new tab opens in (applies to new tabs)"))
        choices(TerminalSettings.NewTab.values().toList(), settings.newTab, { it.label }) { settings.newTab = it }

        content.addView(sectionTitle("LOOK"))
        numberRow(
            "Font size", settings.fontSize, TerminalSettings.FONT_PRESETS,
            TerminalSettings.FONT_RANGE.first, TerminalSettings.FONT_RANGE.last, { "$it sp" },
        ) { settings.fontSize = it }
        numberRow(
            "Scrollback", settings.scrollback, TerminalSettings.SCROLLBACK_PRESETS,
            TerminalSettings.SCROLLBACK_RANGE.first, TerminalSettings.SCROLLBACK_RANGE.last, { "%,d lines".format(it) },
        ) {
            settings.scrollback = it
            TerminalHub.applyScrollback()
        }
        content.addView(muted("Cursor (a program can choose its own)"))
        choices(TerminalSettings.CursorChoice.values().toList(), settings.cursor, { it.label }) { settings.cursor = it }
        switchRow("Blinking cursor", settings.cursorBlink) { settings.cursorBlink = it }
        content.addView(muted("Colors"))
        choices(TerminalSettings.Colors.values().toList(), settings.colors, { it.label }) { settings.colors = it }

        content.addView(sectionTitle("INPUT"))
        switchRow("Extra-keys row", settings.extraKeys) {
            settings.extraKeys = it
            render()
        }
        add("Keys in the row") { askKeys() }
        if (!settings.extraKeys && lockedBecause == null) {
            disableRow(content.getChildAt(content.childCount - 1) as Button, "Turn on Extra-keys row first.")
        }
        add("Order of the keys") { askOrder() }
        if (!settings.extraKeys && lockedBecause == null) {
            disableRow(content.getChildAt(content.childCount - 1) as Button, "Turn on Extra-keys row first.")
        }
        switchRow("Mouse reporting", settings.mouse, note = "Taps and scrolls reach programs that ask for the mouse.") { settings.mouse = it }
        switchRow("Bracketed paste", settings.bracketedPaste, note = "Lets a program tell pasted text from typed text.") {
            settings.bracketedPaste = it
        }
        switchRow("Haptic feedback on key presses", settings.haptic) { settings.haptic = it }
        content.addView(muted("On the terminal bell"))
        choices(TerminalSettings.Bell.values().toList(), settings.bell, { it.label }) { settings.bell = it }

        content.addView(sectionTitle("QUICK PANEL"))
        numberRow(
            "Default height", settings.panelHeight, TerminalSettings.PANEL_PRESETS,
            TerminalSettings.PANEL_RANGE.first, TerminalSettings.PANEL_RANGE.last, { "$it% of the screen" },
        ) { settings.setPanelDefault(it) }
        switchRow("Reopen where it was", settings.panelReopen, note = "Opens the panel as you left it, and at the height you dragged it to.") {
            settings.panelReopen = it
        }

        content.addView(sectionTitle("RUN"))
        val runs = runStore(this)
        val remembered = runs.count()
        content.addView(
            muted(
                if (remembered == 0) "Run asks for a project's command once, then remembers it. Nothing is remembered yet."
                else "Run remembers the command for $remembered ${if (remembered == 1) "project or file" else "projects or files"}. " +
                    "Long-press Run to change one.",
            ),
        )
        if (remembered > 0) {
            add("Forget the remembered commands") {
                AppTheme.dialogBuilder(this)
                    .setTitle("Forget the remembered commands?")
                    .setMessage("Run asks again the next time each project or file is run.")
                    .setPositiveButton("Forget") { _, _ ->
                        runs.forgetAll()
                        toast("Run will ask again")
                        render()
                    }
                    .setNegativeButton("Cancel", null)
                    .show().also { AppTheme.styleDialog(it, this) }
            }
        }

        content.addView(sectionTitle("ADVANCED"))
        tweakRows(Tweaks.Group.TERMINAL)

        lockedBecause = null
        defaultsSection(
            question = "Put the terminal settings back to their defaults? Termux and the installed server stay as they are.",
            done = "Terminal settings returned to default",
            label = "Reset terminal settings",
        ) {
            settings.reset()
            TweakSettings(this).reset(Tweaks.Group.TERMINAL)
            TerminalHub.applyScrollback()
            TerminalHub.applyKeep()
        }
    }

    private fun renderStatus() {
        if (settings.backend == TerminalSettings.Backend.BUILTIN) {
            renderBuiltinStatus()
            return
        }
        content.addView(sectionTitle("TERMUX STATUS"))
        val s = status
        if (s == null) {
            content.addView(muted("Checking…"))
            return
        }
        content.addView(muted("Termux: " + (s.version?.let { "installed, version $it" } ?: "not installed")))
        if (s.version == null) add("Download Termux") { setup.offerDownload() }

        content.addView(muted("Run-command permission: " + if (s.permission) "granted" else "not granted"))
        if (s.version != null && !s.permission) add("Grant permission") { setup.requestPermission() }

        val failed = s.outcome as? CheckOutcome.Failed
        val external = when {
            s.outcome is CheckOutcome.Ready -> "allowed"
            failed?.problem == TermuxProblem.EXTERNAL_APPS_OFF -> "not allowed"
            failed != null -> "unknown. ${failed.problem.explanation}"
            else -> "unknown"
        }
        content.addView(muted("Commands from other apps: $external"))
        if (failed != null) add("Show setup help") { setup.showHelp(failed) }
        if (s.version != null) add("Open Termux") { setup.openTermux() }
        content.addView(muted("Server: " + if (s.running != null) "running" else "not running"))
        add("Check again") { check() }

        content.addView(sectionTitle("SERVER"))
        val installed = (s.outcome as? CheckOutcome.Ready)?.let { it.installed ?: "none" } ?: "unknown"
        content.addView(muted("Installed version: $installed   ·   Shipped version: ${s.shipped}"))
        val error = TerminalHub.lastError
        if (error != null) content.addView(muted("Last error: $error"))
        val doing = busyWith
        if (doing != null) {
            content.addView(muted(doing))
            return
        }
        // Restarting ends the shells of the running server.
        add("Reinstall (ends open sessions)") { server("Reinstalling…", reinstall = true) }
        add("Update (ends open sessions)") { server("Updating…", restart = true) }
        add("Start") { server("Starting…") }
        add("Stop (ends open sessions)") {
            busyWith = "Stopping…"
            render()
            TerminalHub.stopServer {
                busyWith = null
                check()
            }
        }
        add("Restart (ends open sessions)") { server("Restarting…", restart = true) }
    }

    private fun renderBuiltinStatus() {
        content.addView(sectionTitle("BUILT-IN ENVIRONMENT"))
        val alpine = BuiltinEnv.installedRelease(this)
        val arch = BuiltinEnv.alpineArch() ?: "unsupported"
        val wctermOk = BuiltinEnv.wctermBinary(this).isFile
        val running = status?.running != null
        content.addView(muted("Alpine Linux ($arch): " + (alpine?.let { "installed ($it)" } ?: "not installed yet")))
        if (BuiltinEnv.needsUpdate(this)) {
            content.addView(muted("This Linux is older than the app expects (${BuiltinEnv.MINIMUM_SERIES} or newer). Updating sets it up again: open sessions end and programs installed inside it, such as language servers, have to be installed again. Your files and home folder stay."))
        }
        content.addView(muted("Server binary: " + if (wctermOk) "ready" else "missing"))
        content.addView(muted("Server: " + if (running) "running" else "not running"))
        val error = TerminalHub.lastError
        if (error != null) content.addView(muted("Last error: $error"))
        val doing = busyWith
        if (doing != null) {
            content.addView(muted(doing))
            return
        }
        add(if (alpine == null) "Install Alpine Linux" else "Reinstall Alpine Linux (ends open sessions)") {
            server("Setting up Alpine Linux…", reinstall = true)
        }
        add("Start") { server("Starting…") }
        add("Stop (ends open sessions)") {
            busyWith = "Stopping…"
            render()
            TerminalHub.stopServer {
                busyWith = null
                check()
            }
        }
        add("Restart (ends open sessions)") { server("Restarting…", restart = true) }
    }

    private fun server(doing: String, reinstall: Boolean = false, restart: Boolean = false) {
        busyWith = doing
        render()
        TerminalHub.ensureServer(reinstall, restart) { failed ->
            busyWith = null
            if (isDestroyed) return@ensureServer
            if (failed != null) setup.showHelp(failed)
            check()
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun askShell() {
        val input = EditText(this).apply {
            setText(settings.shell)
            hint = "/data/data/com.termux/files/usr/bin/zsh"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle("Shell").setView(box)
            .setPositiveButton("Set", null).setNegativeButton("Cancel", null).show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val path = input.text.toString().trim()
            if (!TerminalSettings.isShell(path)) {
                input.error = "Type a full path that starts with /."
            } else {
                settings.shell = path
                dialog.dismiss()
                render()
            }
        }
    }

    private fun askOrder() {
        val input = android.widget.EditText(this).apply { setText(settings.keys.joinToString(" ")) }
        AppTheme.dialogBuilder(this)
            .setTitle("Order of the keys")
            .setMessage("Key names with spaces between, first key first.")
            .setView(input)
            .setPositiveButton("Set") { _, _ ->
                if (!settings.order(input.text.toString())) {
                    Toast.makeText(this, "Use each key that is in the row, once.", Toast.LENGTH_LONG).show()
                }
                render()
            }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun askKeys() {
        val all = TerminalSettings.ALL_KEYS
        val chosen = settings.keys.toMutableSet()
        AppTheme.dialogBuilder(this)
            .setTitle("Keys in the row")
            .setMultiChoiceItems(all.toTypedArray(), BooleanArray(all.size) { all[it] in chosen }) { _, i, on ->
                if (on) chosen.add(all[i]) else chosen.remove(all[i])
            }
            .setPositiveButton("Save") { _, _ -> settings.keys = all.filter { it in chosen } }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private companion object {
        const val REQ_NOTIFICATIONS = 4101
    }
}
