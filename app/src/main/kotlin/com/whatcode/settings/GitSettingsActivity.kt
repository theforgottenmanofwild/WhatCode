package com.whatcode.settings

import android.content.Context
import com.whatcode.git.GitPrefs
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Git: how Pull works, how a diff is shown and the change bars of the editor. */
class GitSettingsActivity : SettingsPage("Git") {

    private val prefs by lazy { getSharedPreferences(GitPrefs.FILE, Context.MODE_PRIVATE) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle("PULL"))
        val mode = prefs.getString(GitPrefs.PULL_MODE, GitPrefs.DEFAULT_PULL_MODE)
        choices(GitPrefs.PULL_CHOICES, GitPrefs.PULL_CHOICES.firstOrNull { it.first == mode } ?: GitPrefs.PULL_CHOICES.first(), { it.second }) {
            prefs.edit().putString(GitPrefs.PULL_MODE, it.first).apply()
        }
        content.addView(muted("How the Pull button of the Git panel brings in the other commits. Holding the button picks another way."))

        content.addView(sectionTitle("DIFF"))
        numberRow(
            "Lines of context", prefs.getInt(GitPrefs.CONTEXT, GitPrefs.DEFAULT_CONTEXT).coerceIn(GitPrefs.MIN_CONTEXT, GitPrefs.MAX_CONTEXT),
            GitPrefs.CONTEXT_PRESETS, GitPrefs.MIN_CONTEXT, GitPrefs.MAX_CONTEXT,
            note = "How many unchanged lines are shown around each change.",
        ) { prefs.edit().putInt(GitPrefs.CONTEXT, it).apply() }
        switchRow(
            "Ignore whitespace", prefs.getBoolean(GitPrefs.IGNORE_SPACE, GitPrefs.DEFAULT_IGNORE_SPACE),
            note = "Changes in spaces and tabs alone are left out. Parts of a change cannot be staged or discarded while this is on.",
        ) { prefs.edit().putBoolean(GitPrefs.IGNORE_SPACE, it).apply() }
        content.addView(muted("Layout:"))
        val layout = prefs.getInt(GitPrefs.LAYOUT, GitPrefs.DEFAULT_LAYOUT).coerceIn(0, GitPrefs.LAYOUT_LABELS.lastIndex)
        choices(GitPrefs.LAYOUT_LABELS.indices.toList(), layout, { GitPrefs.LAYOUT_LABELS[it] }) {
            prefs.edit().putInt(GitPrefs.LAYOUT, it).apply()
        }

        content.addView(sectionTitle("EDITOR"))
        switchRow(
            "Change bars", prefs.getBoolean(GitPrefs.CHANGE_BARS, GitPrefs.DEFAULT_CHANGE_BARS),
            note = "Bars beside the lines that differ from the last commit.",
        ) { prefs.edit().putBoolean(GitPrefs.CHANGE_BARS, it).apply() }

        defaultsSection("Put the Git choices back to their defaults?", "Git returned to default") {
            val edit = prefs.edit()
            GitPrefs.KEYS.forEach { edit.remove(it) }
            edit.apply()
        }
    }
}
