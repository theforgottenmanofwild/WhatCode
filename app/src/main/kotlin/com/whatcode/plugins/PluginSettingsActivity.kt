package com.whatcode.plugins

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/** The settings page of one plugin, drawn from the `settings` its manifest declares. The rules are in [PluginConfig]. */
class PluginSettingsActivity : SettingsPage("Plugin settings") {

    private val id get() = intent.getStringExtra(EXTRA_ID).orEmpty()

    override fun onResume() {
        super.onResume()
        if (built) render()
    }

    override fun render() {
        content.removeAllViews()
        val store = PluginHub.store(this)
        val plugin = store.get(id)
        if (plugin == null) {
            content.addView(muted("This plugin is not installed."))
            return
        }
        val data = store.data(plugin.manifest.id)
        val config = PluginConfig(plugin.manifest, data)

        content.addView(TextView(this).apply {
            text = plugin.manifest.name
            setTextColor(colorText)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        })
        if (config.declared.isEmpty()) {
            content.addView(muted("This plugin has no settings."))
            return
        }

        fun changed() {
            data.flush()
            PluginHub.runner(this).configChanged(plugin.manifest.id)
        }

        fun save(key: String, value: Any) {
            val why = config.set(key, value)
            if (why == null) changed() else Toast.makeText(this, why, Toast.LENGTH_LONG).show()
        }

        for (setting in config.declared) {
            val value = config.value(setting.key) ?: setting.default
            val note = setting.description.ifEmpty { null }
            when (setting.type) {
                SettingType.BOOLEAN -> switchRow(setting.title, value as Boolean, note) { save(setting.key, it) }
                SettingType.CHOICE -> {
                    content.addView(sectionTitle(setting.title.uppercase()))
                    if (note != null) content.addView(muted(note))
                    choices(setting.choices.map { it.value }, value as String, { setting.labelOf(it) }) { save(setting.key, it) }
                }
                SettingType.NUMBER, SettingType.TEXT -> {
                    content.addView(
                        wide("${setting.title}   ·   $value") {
                            ask(setting, value.toString()) { save(setting.key, it); render() }
                        },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply { setMargins(0, dp(4), 0, dp(4)) },
                    )
                    if (note != null) content.addView(muted(note))
                }
            }
        }

        defaultsSection("Put every setting of this plugin back to its default?", "Returned to the defaults") {
            config.reset()
            changed()
        }
    }

    /** Asks for a number or a line of text. The dialog stays, with the reason, until the value is one the setting takes. */
    private fun ask(setting: PluginSettingDecl, now: String, onValue: (Any) -> Unit) {
        val number = setting.type == SettingType.NUMBER
        val input = EditText(this).apply {
            setText(now)
            setSingleLine()
            inputType =
                if (number) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSelection(text.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val wanted = if (number) "From ${setting.min} to ${setting.max}." else "Up to ${setting.maxLength} characters."
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(setting.title)
            .setMessage(wanted)
            .setView(box)
            .setPositiveButton("Set", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        AppTheme.styleDialog(dialog, this)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = input.text.toString()
            val value = setting.check(if (number) typed.trim().toLongOrNull() else typed)
            if (value == null) {
                input.error = wanted
            } else {
                dialog.dismiss()
                onValue(value)
            }
        }
        input.requestFocus()
    }

    companion object {
        private const val EXTRA_ID = "id"

        fun intentFor(context: Context, id: String): Intent =
            Intent(context, PluginSettingsActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
