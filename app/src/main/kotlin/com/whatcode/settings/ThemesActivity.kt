package com.whatcode.settings

import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.whatcode.plugins.PluginTheme
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import com.whatcode.ui.ThemeFile

/**
 * Settings > Appearance > Your themes: the themes the person added. One can be made in the visual editor
 * ([ThemeEditActivity]) or from JSON, used, changed, duplicated, exported and deleted.
 */
class ThemesActivity : SettingsPage("Your themes") {

    private val settings by lazy { AppearanceSettings(this) }
    private var exporting = ""

    override fun onResume() {
        super.onResume()
        if (built) rebuild()
    }

    override fun render() {
        content.removeAllViews()
        val mine = UserThemes.load(this)
        content.addView(muted(
            if (mine.isEmpty()) "You have not added a theme yet."
            else "${mine.size} of ${ThemeFile.MAX_THEMES}. Tap one to use, change, export or delete it."
        ))
        for (theme in mine) {
            val chosen = settings.accent.key == ThemeFile.keyOf(theme.id)
            content.addView(wide((if (chosen) "✓  " else "     ") + theme.name) { actions(theme) }, rowParams())
        }
        content.addView(sectionTitle("ADD"))
        content.addView(wide("New theme") { open(null) }, rowParams())
        content.addView(wide("Add from JSON") { fromJson("") }, rowParams())
        content.addView(wide("Import a file") { pickFile() }, rowParams())
        if (mine.isNotEmpty()) content.addView(wide("Export all to a file") { export(mine, "whatcode-themes.json") }, rowParams())
    }

    private fun rowParams() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, 0) }

    private fun open(id: String?) = startActivity(Intent(this, ThemeEditActivity::class.java).putExtra(ThemeEditActivity.EXTRA_ID, id))

    private fun actions(theme: PluginTheme) {
        val names = arrayOf("Use this theme", "Edit", "Duplicate", "Export to a file", "Delete")
        AppTheme.dialogBuilder(this).setTitle(theme.name).setItems(names) { _, i ->
            when (i) {
                0 -> {
                    UserThemes.load(this).firstOrNull { it.id == theme.id }?.let { settings.accent = com.whatcode.ui.AccentRegistry.from(ThemeFile.keyOf(it.id)) }
                    rebuild()
                }
                1 -> open(theme.id)
                2 -> duplicate(theme)
                3 -> export(listOf(theme), "${theme.id}.json")
                else -> confirmDelete(theme)
            }
        }.show().also { AppTheme.styleDialog(it, this) }
    }

    private fun duplicate(theme: PluginTheme) {
        val mine = UserThemes.load(this)
        if (mine.size >= ThemeFile.MAX_THEMES) return full()
        val name = "${theme.name.take(35)} copy"
        UserThemes.save(this, mine + ThemeFile.copy(theme, ThemeFile.freeId(name, mine.map { it.id }), name))
        render()
    }

    private fun full() = toast("You can have up to ${ThemeFile.MAX_THEMES} themes. Delete one first.")

    private fun confirmDelete(theme: PluginTheme) {
        AppTheme.dialogBuilder(this).setTitle("Delete ${theme.name}?")
            .setMessage("This cannot be undone. If it is in use, the accent goes back to Blue.")
            .setPositiveButton("Delete") { _, _ ->
                if (settings.accent.key == ThemeFile.keyOf(theme.id)) settings.accent = com.whatcode.ui.AccentColor.BLUE
                UserThemes.save(this, UserThemes.load(this).filter { it.id != theme.id })
                rebuild()
            }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    /** A box to type or paste JSON in; it stays open while the text cannot be read. */
    private fun fromJson(start: String) {
        val input = EditText(this).apply {
            setText(start)
            hint = "{ \"id\": \"ocean\", \"name\": \"Ocean\", \"accent\": \"#176EB5\" }"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 13f
            gravity = Gravity.TOP
            minLines = 8
            maxLines = 14
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle("Add from JSON").setView(input)
            .setPositiveButton("Add", null).setNegativeButton("Cancel", null).create()
        dialog.show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val read = ThemeFile.read(input.text.toString())
            if (read.error != null) input.error = read.error else {
                dialog.dismiss()
                offer(read.themes)
            }
        }
    }

    /** Adds [incoming], asking first when some would replace a theme of the person's. */
    private fun offer(incoming: List<PluginTheme>) {
        val merged = ThemeFile.merge(UserThemes.load(this), incoming)
        fun add() {
            UserThemes.save(this, merged.list)
            toast("${merged.added} added, ${merged.replaced} replaced" + if (merged.dropped > 0) ", ${merged.dropped} did not fit" else "")
            rebuild()
        }
        if (merged.replaced == 0) return add()
        AppTheme.dialogBuilder(this).setTitle("Replace ${merged.replaced} of your themes?")
            .setMessage("A theme with the same id takes the place of yours.")
            .setPositiveButton("Replace") { _, _ -> add() }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun export(list: List<PluginTheme>, name: String) {
        exporting = ThemeFile.write(list)
        start(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, name), REQ_SAVE)
    }

    private fun pickFile() = start(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_OPEN)

    private fun start(intent: Intent, code: Int) {
        try {
            startActivityForResult(intent, code)
        } catch (_: Exception) {
            toast("No app can handle a file here")
        }
    }

    private fun writeFile(uri: Uri) {
        val text = exporting
        Thread {
            val message = try {
                val out = contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("The file could not be opened")
                out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                "Exported"
            } catch (e: Exception) {
                "Could not save the file: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread { if (!isFinishing) toast(message) }
        }.start()
    }

    private fun readFile(uri: Uri) {
        Thread {
            val read = try {
                val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException("The file could not be opened")
                input.use { stream ->
                    // No more is read than a theme file can hold.
                    val bytes = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (bytes.size() <= ThemeFile.MAX_BYTES) {
                        val n = stream.read(chunk)
                        if (n < 0) break
                        bytes.write(chunk, 0, n)
                    }
                    ThemeFile.read(String(bytes.toByteArray(), Charsets.UTF_8))
                }
            } catch (e: Exception) {
                ThemeFile.Read(emptyList(), "Could not open the file: ${e.message ?: e.javaClass.simpleName}")
            }
            runOnUiThread {
                if (!isFinishing) {
                    if (read.error != null) toast(read.error) else offer(read.themes)
                }
            }
        }.start()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        if (requestCode == REQ_SAVE) writeFile(uri) else if (requestCode == REQ_OPEN) readFile(uri)
    }

    private companion object {
        const val REQ_SAVE = 1
        const val REQ_OPEN = 2
    }
}
