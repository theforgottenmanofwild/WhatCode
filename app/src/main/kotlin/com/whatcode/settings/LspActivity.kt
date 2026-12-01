package com.whatcode.settings

import android.app.AlertDialog
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.editor.Family
import com.whatcode.editor.Highlighter
import com.whatcode.lsp.InstallState
import com.whatcode.lsp.LspCatalog
import com.whatcode.lsp.LspInstalls
import com.whatcode.lsp.LspManager
import com.whatcode.lsp.LspServerSettings
import com.whatcode.lsp.lspStore
import com.whatcode.terminal.TerminalHub
import com.whatcode.lsp.LspSettings
import com.whatcode.lsp.lspSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * The "Language servers" page, opened from Settings > Tools: the limits and the list of servers the app runs itself,
 * then one switch for each language the editor colours, and for a language that is switched on the address
 * (`host:port`) of a remote server and a Test button. The editor reads the choices when a file is shown.
 */
class LspActivity : SettingsPage("Language servers") {

    private val settings by lazy { lspSettings(this) }
    private val ui = Handler(Looper.getMainLooper())
    private val manager by lazy { LspManager({ settings }, { ui.post(it) }) }

    override fun onDestroy() {
        super.onDestroy()
        manager.shutdown()
    }

    override fun render() {
        content.removeAllViews()
        serversOnThisPhone()
        content.addView(sectionTitle("REMOTE SERVER (HOST:PORT)"))
        content.addView(
            muted(
                "Connect the editor to language servers that run on another computer. Switch a language on, then type " +
                    "the address of its server as host:port, for example 192.168.1.20:2087. You get errors and warnings " +
                    "marked in the text, suggestions, hover information, go to definition, format document and rename " +
                    "symbol in the \u22EE menu of the editor.",
            ),
        )
        content.addView(
            muted(
                "The connection is a plain TCP socket and is not encrypted: the text of the file is sent as it is, so " +
                    "use a network you trust, a VPN, or an SSH tunnel. A server that only speaks over stdin and stdout " +
                    "can be put on a port with socat, for example: socat TCP-LISTEN:2087,reuseaddr,fork EXEC:\"server --stdio\"",
            ).apply { setPadding(0, dp(8), 0, 0) },
        )

        content.addView(sectionTitle("LANGUAGES"))
        for (lang in Highlighter.languages) {
            if (lang.family == Family.PLAIN) continue
            content.addView(languageCard(lang.name))
        }
    }

    override fun onStart() {
        super.onStart()
        render()
    }

    /** The limits, then the servers the app can install and start itself, each with a page of its own. */
    private fun serversOnThisPhone() {
        TerminalHub.init(this)
        val choices = LspServerSettings(lspStore(this))
        content.addView(sectionTitle("RUNNING"))
        numberRow(
            "Max servers running at once", choices.maxRunning, LspServerSettings.MAX_PRESETS,
            LspServerSettings.MAX_RANGE.first, LspServerSettings.MAX_RANGE.last,
        ) { choices.maxRunning = it }
        numberRow(
            "Stop idle servers after", choices.idleSeconds, LspServerSettings.IDLE_PRESETS + LspServerSettings.NEVER,
            LspServerSettings.IDLE_RANGE.first, LspServerSettings.IDLE_RANGE.last,
            show = { if (it == LspServerSettings.NEVER) "Never" else "$it seconds" },
        ) { choices.idleSeconds = it }
        switchRow("Start servers only when needed", choices.onlyWhenNeeded, "When off, a started server is kept until the limit pushes it out.") {
            choices.onlyWhenNeeded = it
        }
        content.addView(sectionTitle("SERVERS ON THIS PHONE"))
        content.addView(
            muted(
                "Installed into the terminal's environment and started when a file needs them. " +
                    "A language with a remote server switched on below uses that one instead.",
            ),
        )
        val backend = TerminalHub.settings.backend
        for (def in LspCatalog.all) {
            val state = when (LspInstalls.state(this, def.id)) {
                InstallState.State.NOT_INSTALLED -> "Not installed"
                InstallState.State.INSTALLING -> "Installing\u2026"
                InstallState.State.INSTALLED -> "Installed"
                InstallState.State.UPDATE_AVAILABLE -> "Update available"
            }
            val source = def.sourcesFor(backend).firstOrNull()?.kind?.name?.lowercase()?.replace('_', ' ') ?: "not available"
            val row = wide("${def.spec.name}  \u00B7  $state\n${def.spec.languages.joinToString()}  \u00B7  $source") {
                startActivity(Intent(this, LspServerActivity::class.java).putExtra(LspServerActivity.EXTRA_ID, def.id))
            }
            row.textSize = 13f
            content.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(62)).apply { setMargins(0, dp(4), 0, dp(4)) },
            )
        }
    }

    private fun languageCard(language: String): View {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (settings.enabled(language)) View.VISIBLE else View.GONE
        }
        val status = muted("").apply { setPadding(dp(4), dp(2), 0, dp(6)) }

        card.addView(
            toggle(language, settings.enabled(language)) { on ->
                settings.setEnabled(language, on)
                details.visibility = if (on) View.VISIBLE else View.GONE
                if (on && settings.addressText(language).isEmpty()) askAddress(language, details, status)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, dp(4)) },
        )

        val addressRow = wide(addressLabel(language)) {}
        addressRow.setOnClickListener { askAddress(language, details, status) }
        addressRow.tag = "address"
        details.addView(addressRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(dp(8), 0, 0, dp(4)) })
        details.addView(
            wide("Test connection") { test(language, status) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(dp(8), 0, 0, dp(4)) },
        )
        details.addView(status)
        card.addView(details)
        return card
    }

    private fun addressLabel(language: String): String {
        val text = settings.addressText(language)
        return "Address   \u00B7   " + text.ifEmpty { "not set" }
    }

    private fun refreshAddress(language: String, details: LinearLayout) {
        (details.findViewWithTag<View>("address") as? TextView)?.text = addressLabel(language)
    }

    private fun askAddress(language: String, details: LinearLayout, status: TextView) {
        val input = EditText(this).apply {
            setText(settings.addressText(language))
            hint = "192.168.1.20:2087"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSelection(text.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle("$language server").setView(box)
            .setPositiveButton("Set", null).setNegativeButton("Cancel", null).setNeutralButton("Clear", null).show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (settings.setAddress(language, input.text.toString())) {
                status.text = ""
                refreshAddress(language, details)
                dialog.dismiss()
            } else {
                input.error = "Type it as host:port, such as 192.168.1.20:2087 (a port from 1 to 65535)."
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            settings.setAddress(language, "")
            status.text = ""
            refreshAddress(language, details)
            dialog.dismiss()
        }
    }

    private fun test(language: String, status: TextView) {
        val address = LspSettings.parse(settings.addressText(language))
        if (address == null) {
            status.setTextColor(colorAccent)
            status.text = "Set the address first."
            return
        }
        status.setTextColor(colorMuted)
        status.text = "Connecting to $address\u2026"
        manager.probe(address) { summary, problem ->
            if (isFinishing || isDestroyed) return@probe
            if (summary != null) {
                status.setTextColor(colorText)
                status.text = "Connected. $summary"
            } else {
                status.setTextColor(colorAccent)
                status.text = problem ?: "Could not connect."
            }
        }
    }
}
