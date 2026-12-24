package com.whatcode.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import com.whatcode.lsp.InstallOp
import com.whatcode.lsp.InstallState
import com.whatcode.lsp.LspCatalog
import com.whatcode.lsp.LspInstaller
import com.whatcode.lsp.LspInstalls
import com.whatcode.lsp.LspServerSettings
import com.whatcode.lsp.ServerDef
import com.whatcode.lsp.lspStore
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * The page of one language server, opened from Settings > Tools > Language servers: whether it may run, how long it may
 * take to start, installing it with a progress bar, its initialization options and its features.
 */
class LspServerActivity : SettingsPage("Language server") {

    private val settings by lazy { LspServerSettings(lspStore(this)) }
    private var def: ServerDef? = null
    private var shown = ""
    private val changed: () -> Unit = { if (!isDestroyed && describe() != shown) render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        TerminalHub.init(this)
        def = LspCatalog.byId(intent.getStringExtra(EXTRA_ID).orEmpty())
        super.onCreate(savedInstanceState)
        if (def == null) finish()
    }

    override fun onStart() {
        super.onStart()
        LspInstalls.listen(changed)
        if (def != null) render()
    }

    override fun onStop() {
        super.onStop()
        LspInstalls.forget(changed)
    }

    /** What the installation part shows, so the page is only drawn again when that changes. */
    private fun describe(): String {
        val d = def ?: return ""
        val job = LspInstalls.jobFor(this, d.id)
        return "${LspInstalls.state(this, d.id)} ${job?.id} ${job?.phase} ${job?.stage} ${job?.fraction?.let { (it * 100).toInt() }}"
    }

    override fun render() {
        val d = def ?: return
        shown = describe()
        content.removeAllViews()
        content.addView(sectionTitle(d.spec.name.uppercase()))
        content.addView(muted("${d.description}\nLanguages: ${d.spec.languages.joinToString()}"))
        switchRow("Enabled", settings.enabled(d.id, d.defaultEnabled), "Allowed to run. It starts only when a file needs it.") {
            settings.setEnabled(d.id, it)
            render()
        }
        val off = "Turn on Enabled first.".takeUnless { settings.enabled(d.id, d.defaultEnabled) }
        lockedBecause = off
        numberRow(
            "Startup timeout", settings.startTimeoutSeconds(d.id), LspServerSettings.TIMEOUT_PRESETS,
            LspServerSettings.TIMEOUT_RANGE.first, LspServerSettings.TIMEOUT_RANGE.last, show = { "$it seconds" },
        ) { settings.setStartTimeoutSeconds(d.id, it) }

        lockedBecause = null
        installation(d)
        lockedBecause = off

        content.addView(sectionTitle("INITIALIZATION OPTIONS"))
        val options = settings.initOptions(d.id)
        content.addView(muted(options.ifEmpty { "None." }).apply { setTextIsSelectable(true) })
        add(wide("Edit options (JSON)") { editOptions(d) }.also { if (off != null) disableRow(it, off) })

        content.addView(sectionTitle("FEATURES"))
        for (f in listOf(
            LspServerSettings.Feature.HOVER, LspServerSettings.Feature.COMPLETION, LspServerSettings.Feature.SIGNATURE,
            LspServerSettings.Feature.DIAGNOSTICS, LspServerSettings.Feature.CODE_ACTIONS,
            LspServerSettings.Feature.NAVIGATION, LspServerSettings.Feature.FORMATTING,
            LspServerSettings.Feature.SEMANTIC_TOKENS, LspServerSettings.Feature.INLAY_HINTS,
            LspServerSettings.Feature.CODE_LENS, LspServerSettings.Feature.HIERARCHY, LspServerSettings.Feature.SELECTION_RANGES,
            LspServerSettings.Feature.FOLDING, LspServerSettings.Feature.LINKS,
        )) {
            switchRow(f.label, settings.feature(d.id, f)) { settings.setFeature(d.id, f, it) }
        }

        lockedBecause = null
        defaultsSection(
            question = "Put ${d.spec.name} back to its defaults: whether it is enabled, the startup timeout, the initialization " +
                "options and every feature? An installed program stays installed.",
            done = "${d.spec.name} returned to default",
        ) { settings.reset(d.id) }
    }

    private fun add(view: android.view.View) = content.addView(
        view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    private fun installation(d: ServerDef) {
        content.addView(sectionTitle("INSTALLATION"))
        if (d.external) {
            content.addView(muted("Brought by a plugin. WhatCode does not install it: the program has to be in the terminal's environment already. It is started with:\n${d.launch.joinToString(" ")}").apply { setTextIsSelectable(true) })
            return
        }
        val backend = TerminalHub.settings.backend
        val source = d.sourcesFor(backend).firstOrNull()
        if (source == null) {
            content.addView(muted("Not available for this environment."))
            return
        }
        val where = if (backend == TerminalSettings.Backend.TERMUX) "Termux" else "the built-in Linux"
        content.addView(muted("Into $where with ${source.kind.name.lowercase().replace('_', ' ')}: ${source.packages.joinToString()}"))
        if (!source.verified) content.addView(muted("Not confirmed to work here. ${source.note}"))
        if (!TerminalHub.settings.enabled) {
            content.addView(muted("Servers run in the terminal's environment, which is switched off."))
            add(wide("Terminal settings") { startActivity(android.content.Intent(this, TerminalActivity::class.java)) })
            return
        }
        val job = LspInstalls.jobFor(this, d.id)
        if (job != null && !job.finished) {
            content.addView(muted(job.stage))
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                val fraction = job.fraction
                isIndeterminate = fraction == null
                max = 100
                if (fraction != null) progress = (fraction * 100).toInt()
                progressTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                indeterminateTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                minimumHeight = dp(8)
                setPadding(0, 0, 0, 0)
                foregroundGravity = Gravity.CENTER
            }
            content.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(16)))
            add(wide("Cancel") { LspInstalls.cancel(this, job) })
            return
        }
        val state = LspInstalls.state(this, d.id)
        content.addView(
            muted(
                when (state) {
                    InstallState.State.NOT_INSTALLED -> "Not installed"
                    InstallState.State.INSTALLING -> "Installing…"
                    InstallState.State.INSTALLED -> "Installed"
                    InstallState.State.UPDATE_AVAILABLE -> "Update available"
                },
            ),
        )
        if (job?.phase == LspInstaller.Phase.FAILED) {
            content.addView(muted(job.error ?: "It did not work."))
            add(wide("Copy log") { copy(job.logText()) })
        } else if (job?.phase == LspInstaller.Phase.SUCCEEDED && job.op != InstallOp.CHECK) {
            content.addView(muted("Done"))
        }
        if (state == InstallState.State.NOT_INSTALLED) {
            add(wide("Install") { LspInstalls.enqueue(this, d, InstallOp.INSTALL) })
        } else {
            if (state == InstallState.State.UPDATE_AVAILABLE) add(wide("Update") { LspInstalls.enqueue(this, d, InstallOp.UPDATE) })
            else add(wide("Check for update") { LspInstalls.enqueue(this, d, InstallOp.CHECK) })
            add(wide("Uninstall") { LspInstalls.enqueue(this, d, InstallOp.UNINSTALL) })
        }
    }

    private fun copy(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Install log", text))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    private fun editOptions(d: ServerDef) {
        val input = EditText(this).apply {
            setText(settings.initOptions(d.id))
            hint = "{ }"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 6
            gravity = Gravity.TOP or Gravity.START
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle("Initialization options").setView(box)
            .setPositiveButton("Set", null).setNegativeButton("Cancel", null).show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (settings.setInitOptions(d.id, input.text.toString())) {
                dialog.dismiss()
                render()
            } else {
                input.error = "Type a JSON object, such as {\"key\": true}, or leave it empty."
            }
        }
    }

    companion object {
        const val EXTRA_ID = "server"
    }
}
