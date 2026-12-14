package com.whatcode.settings

import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.plugins.PluginActivity
import com.whatcode.plugins.PluginAddActivity
import com.whatcode.plugins.PluginHub
import com.whatcode.plugins.PluginReview
import com.whatcode.plugins.PluginReviewActivity
import com.whatcode.plugins.runtime.Hook
import com.whatcode.plugins.registry.RegistryView
import com.whatcode.plugins.runtime.HookOrder
import com.whatcode.plugins.web.PluginLinks
import com.whatcode.plugins.web.PluginUpdates
import com.whatcode.ui.AppTheme

/**
 * The Plugins screen, opened from the sidebar and from Settings > Tools: the installed plugins, a search of the public
 * list of plugins, and installing one from a zip file, a GitHub repository or a link.
 * A plugin is never installed
 * from here without its review screen, which lists every permission and every warning first.
 */
class PluginsActivity : SettingsHubPage("Plugins") {

    private val store by lazy { PluginHub.store(this) }

    /** Searching the public plugin list; what it found stays when the screen is drawn again. */
    private val registry by lazy {
        RegistryView(this, palette) { entry, tag -> startActivity(PluginAddActivity.intentFor(this, entry.repo.url, review = tag == null, version = tag)) }
    }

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

    override fun render() {
        content.removeAllViews()
        content.addView(
            muted(
                "Plugins are small programs written in JavaScript that add to WhatCode. Each one lists what it may do " +
                    "before it is installed, and runs only with what you allow.",
            ),
        )

        content.addView(groupTitle("INSTALLED"))
        val plugins = store.list()
        if (plugins.isEmpty()) {
            content.addView(muted("No plugins are installed."))
        } else {
            content.addView(
                group(
                    *plugins.map { p ->
                        val strong = PluginReview.of(p.manifest).strong.size
                        val parts = buildList {
                            add("Version ${p.manifest.version}")
                            add(if (p.state.enabled) "On" else "Off")
                            if (p.state.origin?.dev != null) add("From a folder")
                            if (strong > 0) add(if (strong == 1) "1 strong warning" else "$strong strong warnings")
                            if (store.pending(p.manifest.id) != null) add("Update waits for you")
                            else if (p.state.available != null) add("Update available")
                        }
                        settingRow(SettingsGlyph.PLUGINS, p.manifest.name, parts.joinToString(" · ")) {
                            startActivity(PluginActivity.intentFor(this, p.manifest.id))
                        }
                    }.toTypedArray(),
                ),
            )
        }

        val stepping = Hook.values().map { it to HookOrder.of(plugins, it) }.filter { it.second.isNotEmpty() }
        if (stepping.isNotEmpty()) {
            content.addView(groupTitle("ORDER BEFORE ACTIONS"))
            content.addView(
                muted(
                    "Plugins that step into the same action are asked in this order, the one installed first at the start, " +
                        "so the last has the final word. One that does not answer within a second is passed over.",
                ),
            )
            stepping.forEach { (hook, list) ->
                val names = list.mapIndexed { i, p -> "${i + 1}. ${p.manifest.name}" }.joinToString("\n")
                content.addView(muted("Before ${hook.label}:\n$names").apply { setPadding(0, dp(8), 0, 0) })
            }
        }

        if (plugins.any { it.state.origin?.repo != null }) {
            content.addView(
                wide("Check for updates") { PluginUpdates.check(this, asked = true) { if (!isDestroyed) render() } },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, 0) },
            )
        }

        content.addView(groupTitle("FIND PLUGINS"))
        content.addView(muted("Search the public list of plugins. Choosing one only opens its review; nothing is installed until you press Install there."))
        content.addView(registry.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(8), 0, 0) })

        content.addView(groupTitle("INSTALL"))
        content.addView(muted("Choose a zip file with a plugin.json at its top. You see what the plugin asks for before anything is installed."))
        content.addView(
            wide(if (busy) "Reading the file…" else "Install from a zip file") { if (!busy) pickZip() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, 0) },
        )
        problem?.let { content.addView(muted(it).apply { setPadding(0, dp(12), 0, 0); setTextIsSelectable(true) }) }
        content.addView(
            wide("Install from GitHub or a link") { askLink() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, 0) },
        )

        content.addView(groupTitle("WRITE A PLUGIN"))
        content.addView(
            muted(
                "In Files, open the menu of a folder and choose Load as plugin. A folder without a plugin.json can be given the " +
                    "template of a small plugin to start from. A plugin loaded this way is read again each time you save a file in " +
                    "its folder, and its log is on its page.",
            ),
        )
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
