package com.whatcode.settings

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.plugins.InstalledPlugin
import com.whatcode.plugins.PluginActivity
import com.whatcode.plugins.PluginAddActivity
import com.whatcode.plugins.PluginHub
import com.whatcode.plugins.PluginReview
import com.whatcode.plugins.PluginReviewActivity
import com.whatcode.plugins.registry.RegistryView
import com.whatcode.plugins.runtime.Hook
import com.whatcode.plugins.runtime.HookOrder
import com.whatcode.plugins.web.PluginLinks
import com.whatcode.plugins.web.PluginUpdates
import com.whatcode.ui.AppTheme
import com.whatcode.ui.PluginTile

/**
 * The Plugins screen, opened from the sidebar and from Settings > Tools: two tabs, the installed plugins and the
 * public list of plugins to explore, and installing one from a zip file, a GitHub repository or a link.
 * A plugin is never installed
 * from here without its review screen, which lists every permission and every warning first.
 */
class PluginsActivity : SettingsHubPage("Plugins") {

    private val store by lazy { PluginHub.store(this) }

    /** The public plugin list, drawn for a screen of its own; what it found stays when the screen is drawn again. */
    private val registry by lazy {
        RegistryView(this, palette, roomy = true) { entry, tag -> startActivity(PluginAddActivity.intentFor(this, entry.repo.url, review = tag == null, version = tag)) }
            .also { it.onNavigate = ::fitTabs }
    }

    private var tabsView: View? = null

    /** What the last attempt to install did, when it did not get as far as the review. */
    private var problem: String? = null
    private var busy = false

    override fun onStart() {
        super.onStart()
        Thread({ store.clearOldStaging() }, "plugins-cleanup").apply { isDaemon = true }.start()
    }

    override fun onResume() {
        super.onResume()
        if (built) render()
    }

    /** Which of the two tabs is showing: the installed plugins, or the public list. */
    private var exploring = false

    override fun render() {
        content.removeAllViews()
        tabsView = tabs().also { content.addView(it, fullWidth(bottom = 16)) }
        fitTabs()
        if (exploring) explore() else installed()
    }

    /** A plugin opened from the list has the screen to itself, without the tabs. */
    private fun fitTabs() {
        tabsView?.visibility = if (exploring && registry.canGoBack()) View.GONE else View.VISIBLE
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (exploring && registry.goBack()) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    /** The two tabs as one rounded track with the chosen one filled, as a switch between two views. */
    private fun tabs(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = AppTheme.rounded(this@PluginsActivity, palette.key, 16f, palette.outline)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        val count = store.list().size
        listOf((if (count == 0) "Installed" else "Installed ($count)") to false, "Explore" to true).forEach { (label, explore) ->
            val chosen = exploring == explore
            val tab = TextView(this@PluginsActivity).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                typeface = if (chosen) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (chosen) palette.onAccent else palette.muted)
                background = if (chosen) AppTheme.rounded(this@PluginsActivity, palette.accent, 12f) else AppTheme.pressable(this@PluginsActivity, 0, palette.ripple, 12f)
                isClickable = true
                isFocusable = true
                isSelected = chosen
                contentDescription = if (chosen) "$label, showing" else label
                setOnClickListener {
                    if (!chosen) {
                        exploring = explore
                        render()
                    }
                }
            }
            addView(tab, LinearLayout.LayoutParams(0, dp(44), 1f))
        }
    }

    private fun explore() {
        content.addView(registry.view, fullWidth())
        registry.browseOnce()
    }

    private fun installed() {
        installedList()
        advanced()
    }

    private fun installedList() {
        val plugins = store.list()
        problem?.let { content.addView(muted(it).apply { setPadding(0, 0, 0, dp(12)); setTextIsSelectable(true) }) }
        if (plugins.isEmpty()) content.addView(empty(), fullWidth(bottom = 8))
        plugins.forEach { content.addView(card(it), fullWidth(bottom = 10)) }

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(
            button(if (busy) "Reading the file…" else "Add plugin", true) { if (!busy) addPlugin() },
            LinearLayout.LayoutParams(0, dp(52), 1f),
        )
        if (plugins.any { it.state.origin?.repo != null }) {
            actions.addView(
                button("Check for updates") { PluginUpdates.check(this, asked = true) { if (!isDestroyed) render() } },
                LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(8) },
            )
        }
        content.addView(actions, fullWidth().apply { topMargin = dp(6) })

        val stepping = Hook.values().filter { it.before }.map { it to HookOrder.of(plugins, it) }.filter { it.second.size > 1 }
        if (stepping.isNotEmpty()) {
            content.addView(groupTitle("ORDER BEFORE ACTIONS"))
            val order = stepping.joinToString("\n\n") { (hook, list) ->
                "Before ${hook.label}:\n" + list.mapIndexed { i, p -> "${i + 1}. ${p.manifest.name}" }.joinToString("\n")
            }
            content.addView(group(muted("Plugins that step into the same action are asked in this order, so the last has the final word.").apply { setPadding(dp(16), dp(14), dp(16), dp(4)) }, muted(order).apply { setPadding(dp(16), dp(4), dp(16), dp(14)) }))
        }
    }

    private fun advanced() {
        content.addView(groupTitle("ADVANCED"))
        tweakRows(Tweaks.Group.PLUGINS)
        defaultsSection(
            "Put the script stack size and the highest limits back to how they were? Installed plugins stay.",
            "Plugin choices returned to default",
        ) { TweakSettings(this).reset(Tweaks.Group.PLUGINS) }
    }

    /** What is shown before the first plugin is installed: what plugins are, and the way to the list of them. */
    private fun empty(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(16), dp(32), dp(16), dp(24))
        addView(SettingsGlyphView(this@PluginsActivity, SettingsGlyph.PLUGINS, palette.accent, palette.accentSoft), LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(
            TextView(this@PluginsActivity).apply {
                text = "No plugins yet"
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(colorText)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) },
        )
        addView(
            muted("Plugins are small programs that add to WhatCode. Each one lists what it may do before it is installed, and runs only with what you allow.").apply {
                gravity = Gravity.CENTER
                textSize = 14f
                setPadding(0, dp(6), 0, dp(18))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        addView(
            button("Explore plugins", true) {
                exploring = true
                render()
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)),
        )
    }

    /** One installed plugin, as two targets side by side: the plugin, which opens its page, and its switch. */
    private fun card(p: InstalledPlugin): LinearLayout = LinearLayout(this).apply {
        val m = p.manifest
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = AppTheme.card(this@PluginsActivity, palette, 16f)
        clipToOutline = true
        setPadding(0, 0, dp(10), 0)

        val open = LinearLayout(this@PluginsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            minimumHeight = dp(72)
            background = AppTheme.pressable(this@PluginsActivity, Color.TRANSPARENT, palette.ripple, 16f)
            setPadding(dp(14), dp(14), dp(10), dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { startActivity(PluginActivity.intentFor(this@PluginsActivity, m.id)) }
        }

        open.addView(PluginTile.of(this@PluginsActivity, palette, m.name), LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) })

        val labels = LinearLayout(this@PluginsActivity).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(line(m.name, 16f, colorText).apply { typeface = Typeface.DEFAULT_BOLD })
        val about = listOfNotNull("v${m.version}", m.author.ifEmpty { null }, "from a folder".takeIf { p.state.origin?.dev != null })
        labels.addView(line(about.joinToString(" · "), 12f, colorMuted).apply { setPadding(0, dp(1), 0, 0) })
        if (m.description.isNotEmpty()) {
            labels.addView(line(m.description, 13f, colorText).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(6), 0, 0) })
        }

        val strong = PluginReview.of(m).strong.size
        val notes = listOfNotNull(
            when {
                store.pending(m.id) != null -> "Update waits for you"
                p.state.available != null -> "Update available"
                else -> null
            },
            if (strong == 0) null else if (strong == 1) "1 strong warning" else "$strong strong warnings",
        )
        if (notes.isNotEmpty()) labels.addView(line(notes.joinToString(" · "), 12f, colorAccent).apply { setPadding(0, dp(6), 0, 0) })
        open.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(open, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(
            View(this@PluginsActivity).apply { setBackgroundColor(palette.outline) },
            LinearLayout.LayoutParams(1, dp(40)),
        )

        val on = Switch(this@PluginsActivity).apply {
            isChecked = p.state.enabled
            contentDescription = "${m.name} on"
            thumbTintList = AppTheme.switchTint(palette)
            trackTintList = AppTheme.switchTint(palette)
            setOnCheckedChangeListener { _, checked ->
                store.setEnabled(m.id, checked)
                PluginHub.runner(this@PluginsActivity).sync()
            }
        }
        addView(on, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply { marginStart = dp(8) })
    }

    private fun line(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun fullWidth(bottom: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(bottom) }

    private fun addPlugin() {
        val ways = arrayOf("From a zip file", "From GitHub or a link", "Write your own")
        AppTheme.dialogBuilder(this)
            .setTitle("Add plugin")
            .setItems(ways) { _, which ->
                when (which) {
                    0 -> pickZip()
                    1 -> askLink()
                    else -> explainWriting()
                }
            }
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun explainWriting() {
        AppTheme.dialogBuilder(this)
            .setTitle("Write your own")
            .setMessage(
                "In Files, open the menu of a folder and choose Load as plugin. A folder without a plugin.json can be given " +
                    "a small template to start from. The plugin is read again each time you save a file in that folder.",
            )
            .setPositiveButton("OK", null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun askLink() {
        val input = EditText(this).apply {
            setSingleLine()
            hint = "github.com/owner/name"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle("Install a plugin")
            .setMessage("The address of a GitHub repository, or of a zip file.")
            .setView(box)
            .setPositiveButton("Continue", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = input.text.toString().trim()
            if (PluginLinks.typed(typed) == null) {
                input.error = "A GitHub repository, or an https address that ends in .zip."
            } else {
                dialog.dismiss()
                startActivity(PluginAddActivity.intentFor(this, typed))
            }
        }
        input.requestFocus()
    }

    private fun pickZip() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(i, REQ_ZIP)
        } catch (e: Exception) {
            Toast.makeText(this, "No app can open a file here", Toast.LENGTH_SHORT).show()
        }
    }

    /** Reads and checks the zip away from the screen's thread, then opens the review. */
    private fun stage(uri: Uri) {
        busy = true
        problem = null
        render()
        Thread({
            var error: String? = null
            var token: String? = null
            try {
                val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException("The file could not be opened")
                val result = input.use { store.stage(it) }
                token = result.staged?.token
                error = result.error
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, "Read a plugin zip", e)
                error = "The file could not be read: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread {
                busy = false
                if (isDestroyed) return@runOnUiThread
                if (token != null) startActivity(PluginReviewActivity.intentFor(this, token))
                else problem = error ?: "This is not a plugin."
                render()
            }
        }, "plugins-install").apply { isDaemon = true }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQ_ZIP && resultCode == RESULT_OK && uri != null) stage(uri)
    }

    private companion object {
        const val REQ_ZIP = 1
    }
}
