package com.whatcode.settings

import com.whatcode.ui.SettingsPage

/**
 * The "Bars and chrome" page, opened from Settings > Tools > Code editor: what is around the text of the editor, which
 * is the rows of extra keys and the status bar. Each choice is saved at once; the editor screen reads it when it is
 * shown again.
 */
class BarsActivity : SettingsPage("Bars and chrome") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle("EXTRA KEYS"))
        switchRow(
            "Show the extra keys", settings.showKeyRows,
            note = "The two rows of keys above the keyboard. Off, they are hidden whatever keyboard is used; choose " +
                "which keys they hold in Settings > Tools > Code editor > Key Editor.",
        ) {
            settings.showKeyRows = it
            render()
        }
        switchRow(
            "Hide the extra keys with a hardware keyboard", settings.hideKeysWithKeyboard,
            note = "Hides the rows while a physical keyboard is connected, and shows them again when it is removed.",
            enabled = settings.showKeyRows, why = "Turn on Show the extra keys first.",
        ) { settings.hideKeysWithKeyboard = it }

        content.addView(sectionTitle("STATUS BAR"))
        switchRow(
            "Show the status bar", settings.showStatusBar,
            note = "The bar at the bottom with the line and column, the number of characters, the language and the line ending.",
        ) {
            settings.showStatusBar = it
            render()
        }
        switchRow(
            "Show the current scope", settings.showScope,
            note = "The status bar names the class and function that contain the cursor, such as Foo \u203a run, or the " +
                "Markdown heading above it. It is found from the indentation of the lines, and it is not shown in a text " +
                "of over 200,000 characters or in large file mode.",
            enabled = settings.showStatusBar, why = "Turn on Show the status bar first.",
        ) { settings.showScope = it }

        content.addView(sectionTitle("ADVANCED: EXTRA KEYS"))
        tweakRows(Tweaks.Group.KEYS)
        content.addView(sectionTitle("ADVANCED: STATUS BAR"))
        tweakRows(Tweaks.Group.STATUS)

        defaultsSection(
            "Show the extra keys, the status bar and the current scope, hide the keys with a hardware keyboard, and put every advanced choice back?",
            "Bars and chrome returned to default",
        ) {
            settings.resetBars()
            TweakSettings(this).reset(Tweaks.Group.KEYS, Tweaks.Group.STATUS)
        }
    }
}
