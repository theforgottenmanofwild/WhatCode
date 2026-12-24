package com.whatcode.settings

import com.whatcode.run.ConsoleHistoryStore
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Code editor > Preview and web view: scripts in the HTML preview and the console history. */
class WebViewSettingsActivity : SettingsPage("Preview and web view") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()
        switchRow(
            "Run JavaScript in HTML preview", settings.previewJavascript,
            note = "Off by default for safety. Turn on only when previewing HTML files you trust.",
        ) { settings.previewJavascript = it }
        switchRow(
            "Remember web view console lines", settings.consoleHistory,
            note = "Keeps the lines you type in the web view console, so the up and down arrows bring them back next time. " +
                "Off by default, because a line can hold a password or a token. Turning it off erases them. They are not part of a backup.",
        ) {
            settings.consoleHistory = it
            if (!it) ConsoleHistoryStore(this).clear()
        }

        defaultsSection(
            "Turn off JavaScript in the preview, stop remembering console lines and erase the saved ones?",
            "Preview and web view returned to default",
        ) {
            settings.resetWebView()
            ConsoleHistoryStore(this).clear()
        }
    }
}
