package com.whatcode.settings

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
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
import com.whatcode.lsp.LspUiSettings
import com.whatcode.lsp.lspStore
import com.whatcode.terminal.TerminalHub
import com.whatcode.lsp.LspSettings
import com.whatcode.lsp.lspSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import com.whatcode.ui.ThemedPopup

/**
 * The "Language servers" page, opened from Settings > Tools. It is long, so it is in parts that open and close: the
 * servers the app runs itself, what is drawn for errors and warnings, the card that a tap opens, suggestions, editing,
 * the limits on running servers, and the addresses of remote servers. The editor reads the choices when it comes back.
 */
class LspActivity : SettingsPage("Language servers") {

    enum class Part(val title: String) {
        SERVERS("Servers on this phone"),
        PROBLEMS("Errors and warnings"),
        POPUP("Tap popup"),
        SUGGEST("Suggestions and signatures"),
        EDITING("Editing"),
        RUNNING("Running"),
        REMOTE("Remote servers"), ADVANCED("Advanced"),
    }

    private val settings by lazy { lspSettings(this) }
    private val look by lazy { LspUiSettings(lspStore(this)) }
    private val ui = Handler(Looper.getMainLooper())
    private val manager by lazy { LspManager({ settings }, { ui.post(it) }) }
    private val opened = HashSet<Part>().apply { add(Part.SERVERS) }

    /** Another page can ask for one part to be the open one. A restored page keeps what was open. */
    override fun onPrepare() {
        val asked = Part.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_PART) } ?: return
        opened.clear()
        opened.add(asked)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArray(OPENED, opened.map { it.name }.toTypedArray())
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        val names = savedInstanceState.getStringArray(OPENED) ?: return
        opened.clear()
        opened.addAll(Part.values().filter { it.name in names })
    }

    override fun onDestroy() {
        super.onDestroy()
        manager.shutdown()
    }

    override fun onStart() {
        super.onStart()
        render()
    }

    override fun render() {
        content.removeAllViews()
        content.addView(
            muted(
                "Install a server for your language, then open a file: errors are underlined, tap one to read why. " +
                    "The status bar says LSP and what is going on; tap it for help.",
            ),
        )
        part(Part.SERVERS) { serversOnThisPhone() }
        part(Part.PROBLEMS) { problemChoices() }
        part(Part.POPUP) { popupChoices() }
        part(Part.SUGGEST) { suggestionChoices() }
        part(Part.EDITING) { editingChoices() }
        part(Part.RUNNING) { runningChoices() }
        part(Part.REMOTE) { remoteServers() }
        part(Part.ADVANCED) { tweakRows(Tweaks.Group.LSP) }
        defaultsSection(
            "Put the choices for errors, popups, suggestions, editing, running and Advanced back to how they were? " +
                "Installed servers and remote addresses stay.",
            "Language server choices returned to default",
        ) {
            look.reset()
            TweakSettings(this).reset(Tweaks.Group.LSP)
            val store = lspStore(this)
            for (key in listOf(LspServerSettings.MAX, LspServerSettings.IDLE, LspServerSettings.LAZY, LspServerSettings.LOOSE)) {
                store.put(key, null)
            }
        }
    }

    /** A heading that opens and closes the rows [body] adds under it. */
    private fun part(part: Part, body: () -> Unit) {
        val open = part in opened
        val head = wide((if (open) "\u25BE  " else "\u25B8  ") + part.title) {
            cancelReset()
            if (!opened.remove(part)) opened.add(part)
            render()
        }
        head.setTextColor(colorAccent)
        head.background = AppTheme.pressable(this, palette.surface, palette.ripple, 12f, palette.outline)
        content.addView(
            head,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { setMargins(0, dp(10), 0, dp(4)) },
        )
        if (open) body()
    }

    private fun flagRow(
        label: String, on: Boolean, note: String? = null, enabled: Boolean = true,
        why: String? = null, set: (Boolean) -> Unit,
    ) {
        switchRow(label, on, note, enabled, why) {
            set(it)
            // Some rows are dimmed by others, so the page is drawn again.
            ui.post { render() }
        }
    }

    /** A row that shows the chosen one of a short list, which a tap opens. */
    private fun <E : LspUiSettings.Keyed> pickRow(
        label: String, all: Array<E>, chosen: E, note: String? = null, off: String? = null,
        pick: (E) -> Unit,
    ) {
        val row = wide("$label\n${chosen.label}  \u25BE") {}
        row.textSize = 14f
        row.setOnClickListener {
            cancelReset()
            val popup = ThemedPopup(this, row)
            all.forEachIndexed { i, v -> popup.menu.add(0, i, i, v.label).apply { isCheckable = true; isChecked = v == chosen } }
            popup.setOnMenuItemClickListener { item ->
                pick(all[item.itemId])
                render()
                true
            }
            popup.show()
        }
        row.background = AppTheme.pressable(this, palette.surface, palette.ripple, 12f, palette.outline)
        if (off != null) disableRow(row, off)
        content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(62)).apply { setMargins(0, dp(4), 0, dp(4)) })
        if (note != null) content.addView(muted(note))
    }

    private fun problemChoices() {
        pickRow("Underline", LspUiSettings.Shown.values(), look.shown) { look.shown = it }
        pickRow("Words at the end of the line", LspUiSettings.Inline.values(), look.inline) { look.inline = it }
        flagRow("Marks at the right edge", look.edgeMarks) { look.edgeMarks = it }
        flagRow("Easy taps", look.easyTaps, "A tap just beside a short error counts as a tap on it.") { look.easyTaps = it }
        flagRow("Fade unused code", look.fadeUnused) { look.fadeUnused = it }
        flagRow("Strike through deprecated names", look.strikeDeprecated) { look.strikeDeprecated = it }
        flagRow("State and counts in the status bar", look.statusChip) { look.statusChip = it }
        flagRow(
            "Say why nothing works", look.chipHints, "Such as set up, switched off or no project, in the status bar.",
            enabled = look.statusChip, why = "Turn on State and counts in the status bar first.",
        ) { look.chipHints = it }
    }

    private fun popupChoices() {
        pickRow("What opens it", LspUiSettings.Tap.values(), look.tap) { look.tap = it }
        flagRow("Show the whole reason at once", look.popupExpanded, "When off, a long reason has a More button.") { look.popupExpanded = it }
        numberRow(
            "Lines before More", look.popupLines, LspUiSettings.POPUP_LINES_PRESETS,
            LspUiSettings.POPUP_LINES_RANGE.first, LspUiSettings.POPUP_LINES_RANGE.last,
            enabled = !look.popupExpanded, why = "Turn off Show the whole reason at once first.",
        ) { look.popupLines = it }
        numberRow(
            "Tallest popup", look.popupHeight, LspUiSettings.POPUP_HEIGHT_PRESETS,
            LspUiSettings.POPUP_HEIGHT_RANGE.first, LspUiSettings.POPUP_HEIGHT_RANGE.last, show = { "$it% of the screen" },
        ) { look.popupHeight = it }
        numberRow(
            "Close by itself", look.popupSeconds, LspUiSettings.POPUP_SECONDS_PRESETS,
            LspUiSettings.POPUP_SECONDS_RANGE.first, LspUiSettings.POPUP_SECONDS_RANGE.last,
            show = { if (it == 0) "Never" else "After $it seconds" },
        ) { look.popupSeconds = it }
        flagRow("Buttons", look.popupActions, "Quick fix, definition, references and copy.") { look.popupActions = it }
        flagRow("Offer quick fixes", look.fixesInPopup, enabled = look.popupActions, why = "Turn on Buttons first.") { look.fixesInPopup = it }
        flagRow("Styled text", look.markdown, "Code and headings in the information about a name.") { look.markdown = it }
        numberRow(
            "Mouse or pen rest", look.hoverDelay, LspUiSettings.HOVER_DELAY_PRESETS,
            LspUiSettings.HOVER_DELAY_RANGE.first, LspUiSettings.HOVER_DELAY_RANGE.last,
            show = { if (it == 0) "Off" else "$it ms" }, note = "How long a resting pointer takes to open the popup.",
        ) { look.hoverDelay = it }
    }

    private fun suggestionChoices() {
        content.addView(muted("These are the suggestions of a language server. The words of the open files are set up on their own page."))
        content.addView(
            wide("Word suggestions  \u203a") { startActivity(Intent(this, CompletionActivity::class.java)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
        flagRow("Types and notes beside suggestions", look.completionDetails) { look.completionDetails = it }
        flagRow("Kind marks", look.completionKinds, "Whether it is a function, a class, a variable and so on.") { look.completionKinds = it }
        flagRow("Add imports", look.completionImports) { look.completionImports = it }
        flagRow("Match letters anywhere", look.completionFuzzy, "gEBI finds getElementById.") { look.completionFuzzy = it }
        numberRow(
            "Most suggestions", look.completionMax, LspUiSettings.COMPLETION_MAX_PRESETS,
            LspUiSettings.COMPLETION_MAX_RANGE.first, LspUiSettings.COMPLETION_MAX_RANGE.last,
        ) { look.completionMax = it }
        numberRow(
            "Rows in view", look.completionRows, LspUiSettings.COMPLETION_ROWS_PRESETS,
            LspUiSettings.COMPLETION_ROWS_RANGE.first, LspUiSettings.COMPLETION_ROWS_RANGE.last,
        ) { look.completionRows = it }
        flagRow("Signature help", look.signature, "The parameters of the call you are typing.") { look.signature = it }
        flagRow("Follow the parameter", look.signatureFollows, enabled = look.signature, why = "Turn on Signature help first.") { look.signatureFollows = it }
    }

    private fun editingChoices() {
        flagRow("Format on save", look.formatOnSave, "Only when you save yourself, not on autosave.") { look.formatOnSave = it }
        flagRow("Highlight other uses", look.highlightUses, "Of the name the cursor is on.") { look.highlightUses = it }
        flagRow(
            "Semantic colors", look.semanticColors,
            "The server colors names by what they are (a class, a constant, a function) over the built-in colors.",
        ) { look.semanticColors = it }
        numberRow(
            "Biggest file", look.semanticMax, LspUiSettings.SEMANTIC_MAX_PRESETS,
            LspUiSettings.SEMANTIC_MAX_RANGE.first, LspUiSettings.SEMANTIC_MAX_RANGE.last,
            show = { "${it / 1000}k characters" }, enabled = look.semanticColors, why = "Turn on Semantic colors first.",
            note = "Longer files get no semantic colors. A file longer than 60k is asked about a screenful at a time.",
        ) { look.semanticMax = it }
        flagRow(
            "Inlay hints", look.inlayHints,
            "Types and parameter names the server knows, written faintly at the end of the line. Tap one to read it in full.",
        ) { look.inlayHints = it }
        pickRow("Which hints", LspUiSettings.InlayKinds.values(), look.inlayKinds,
            off = "Turn on Inlay hints first.".takeUnless { look.inlayHints },
        ) { look.inlayKinds = it }
        flagRow(
            "Hide hints and lenses on the line you type on", look.inlayHideTyping,
            "The hints and the code lens of that line come back when the cursor moves to another line.",
            enabled = look.inlayHints || look.codeLens, why = "Turn on Inlay hints or Code lens first.",
        ) { look.inlayHideTyping = it }
        numberRow(
            "Biggest file for hints", look.inlayMax, LspUiSettings.INLAY_MAX_PRESETS,
            LspUiSettings.INLAY_MAX_RANGE.first, LspUiSettings.INLAY_MAX_RANGE.last,
            show = { "${it / 1000}k characters" }, enabled = look.inlayHints, why = "Turn on Inlay hints first.",
            note = "Longer files get no hints. A file longer than 30k is asked about a screenful at a time.",
        ) { look.inlayMax = it }
        flagRow(
            "Code lens", look.codeLens,
            "Small tappable lines at the end of a line of code, such as 3 references or Run test.",
        ) { look.codeLens = it }
        pickRow("Which lenses", LspUiSettings.LensKinds.values(), look.lensKinds,
            off = "Turn on Code lens first.".takeUnless { look.codeLens },
        ) { look.lensKinds = it }
        numberRow(
            "Biggest file for code lens", look.lensMax, LspUiSettings.LENS_MAX_PRESETS,
            LspUiSettings.LENS_MAX_RANGE.first, LspUiSettings.LENS_MAX_RANGE.last,
            show = { "${it / 1000}k characters" }, enabled = look.codeLens, why = "Turn on Code lens first.",
            note = "Longer files get no code lens.",
        ) { look.lensMax = it }
        pickRow(
            "Symbols in the project", LspUiSettings.SymbolKinds.values(), look.symbolKinds,
            "Which symbols the project search in the \u22EE menu lists.",
        ) { look.symbolKinds = it }
        numberRow(
            "Most symbols listed", look.symbolMax, LspUiSettings.SYMBOL_MAX_PRESETS,
            LspUiSettings.SYMBOL_MAX_RANGE.first, LspUiSettings.SYMBOL_MAX_RANGE.last,
            note = "The best fits of what the servers find are kept.",
        ) { look.symbolMax = it }
        flagRow(
            "Call and type hierarchy", look.hierarchy,
            "Call hierarchy and Type hierarchy in More language server actions: who calls a function and what it calls, the parents and children of a class.",
        ) { look.hierarchy = it }
        numberRow(
            "Deepest hierarchy level", look.hierarchyDepth, LspUiSettings.HIERARCHY_DEPTH_PRESETS,
            LspUiSettings.HIERARCHY_DEPTH_RANGE.first, LspUiSettings.HIERARCHY_DEPTH_RANGE.last,
            show = { "$it levels" }, enabled = look.hierarchy, why = "Turn on Call and type hierarchy first.",
            note = "An entry this many levels down is shown but not opened further.",
        ) { look.hierarchyDepth = it }
        numberRow(
            "Most entries under one name", look.hierarchyMax, LspUiSettings.HIERARCHY_MAX_PRESETS,
            LspUiSettings.HIERARCHY_MAX_RANGE.first, LspUiSettings.HIERARCHY_MAX_RANGE.last,
            enabled = look.hierarchy, why = "Turn on Call and type hierarchy first.",
            note = "A name with more below it lists the first ones and counts the rest.",
        ) { look.hierarchyMax = it }
        flagRow(
            "Smarter expand selection", look.selectionRanges,
            "The Expand selection key also takes the steps a language server knows: an expression, a statement, a block.",
        ) { look.selectionRanges = it }
        flagRow(
            "Folding from servers", look.foldingRanges,
            "The blocks a language server says can be folded are added to the ones the editor finds by brackets and indentation.",
        ) { look.foldingRanges = it }
        flagRow(
            "Links from servers", look.documentLinks,
            "The server finds links in the text, such as a path in an import or a src or href. Tap one to open its file or page from a card.",
        ) { look.documentLinks = it }
        flagRow(
            "Underline links", look.linksMarked, "A faint line under each link the server found, so that you see what can be tapped.",
            enabled = look.documentLinks, why = "Turn on Links from servers first.",
        ) { look.linksMarked = it }
        flagRow(
            "Breadcrumbs from servers", look.breadcrumbs,
            "The status bar names what holds the cursor, such as a class and its function, from the outline a language server gives; tap it for the list.",
        ) { look.breadcrumbs = it }
    }

    private fun runningChoices() {
        val choices = LspServerSettings(lspStore(this))
        flagRow(
            "Work on files outside a project", choices.looseFiles,
            "A single file with no package.json, pyproject.toml and so on still gets errors and suggestions.",
        ) { choices.looseFiles = it }
        numberRow(
            "Max servers running at once", choices.maxRunning, LspServerSettings.MAX_PRESETS,
            LspServerSettings.MAX_RANGE.first, LspServerSettings.MAX_RANGE.last,
        ) { choices.maxRunning = it }
        numberRow(
            "Stop idle servers after", choices.idleSeconds, LspServerSettings.IDLE_PRESETS + LspServerSettings.NEVER,
            LspServerSettings.IDLE_RANGE.first, LspServerSettings.IDLE_RANGE.last,
            show = { if (it == LspServerSettings.NEVER) "Never" else "$it seconds" },
        ) { choices.idleSeconds = it }
        flagRow("Start servers only when needed", choices.onlyWhenNeeded, "When off, a started server is kept until the limit pushes it out.") {
            choices.onlyWhenNeeded = it
        }
    }

    /** The servers the app can install and start itself, each with a page of its own. */
    private fun serversOnThisPhone() {
        TerminalHub.init(this)
        val choices = LspServerSettings(lspStore(this))
        flagRow(
            "Offer to set up a server", look.offerSetup,
            "When a file is shown that has none installed, ask once for each language and each time the app starts.",
        ) { look.offerSetup = it }
        content.addView(
            muted(
                "Installed into the terminal's environment and started when a file needs them. " +
                    "Tap one to install it or change its features.",
            ),
        )
        val backend = TerminalHub.settings.backend
        for (def in LspCatalog.all) {
            val state = if (def.external) {
                if (choices.enabled(def.id, def.defaultEnabled)) "From a plugin" else "From a plugin, off"
            } else when (LspInstalls.state(this, def.id)) {
                InstallState.State.NOT_INSTALLED -> "Not installed"
                InstallState.State.INSTALLING -> "Installing\u2026"
                InstallState.State.INSTALLED -> if (choices.enabled(def.id, def.defaultEnabled)) "\u2713 Installed" else "Installed, off"
                InstallState.State.UPDATE_AVAILABLE -> "Update available"
            }
            val source = if (def.external) "started with ${def.launch.first()}" else def.sourcesFor(backend).firstOrNull()?.kind?.name?.lowercase()?.replace('_', ' ') ?: "not available"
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

    private fun remoteServers() {
        content.addView(
            wide("Language servers over SSH  \u203a") { startActivity(Intent(this, RemoteServersActivity::class.java)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(8)) },
        )
        content.addView(
            muted(
                "Connect the editor to language servers that run on another computer. Switch a language on, then type " +
                    "the address of its server as host:port, for example 192.168.1.20:2087. A language switched on here " +
                    "uses that server instead of one on this phone.",
            ),
        )
        content.addView(
            muted(
                "The connection is a plain TCP socket and is not encrypted: the text of the file is sent as it is, so " +
                    "use a network you trust, a VPN, or an SSH tunnel. A server that only speaks over stdin and stdout " +
                    "can be put on a port with socat, for example: socat TCP-LISTEN:2087,reuseaddr,fork EXEC:\"server --stdio\"",
            ).apply { setPadding(0, dp(8), 0, 0) },
        )
        for (lang in Highlighter.languages) {
            if (lang.family == Family.PLAIN) continue
            content.addView(languageCard(lang.name))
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

    companion object {
        /** The name of the [Part] to open. */
        const val EXTRA_PART = "part"
        private const val OPENED = "opened"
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
