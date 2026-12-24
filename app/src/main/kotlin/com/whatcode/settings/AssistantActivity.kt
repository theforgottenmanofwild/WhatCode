package com.whatcode.settings

import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.assistant.AssistantSettings
import com.whatcode.assistant.assistantSettings
import com.whatcode.ErrorLog
import com.whatcode.git.GitUi
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Assistant: the switch, the service's address and model, how much text is sent, and the key. */
class AssistantActivity : SettingsPage("Assistant") {

    private val settings by lazy { assistantSettings(this) }

    override fun render() {
        content.removeAllViews()
        switchRow(
            "Use the assistant", settings.enabled,
            "Off until you turn it on. It explains selected code, helps with a problem and writes a commit message. " +
                "Nothing is sent until you start one of these and press Send on the text that is shown. " +
                "No usage data is collected or sent.",
        ) {
            settings.enabled = it
            render()
        }
        if (settings.enabled) service()

        defaultsSection(
            question = "Turn the assistant off and forget the address, the model and the most text sent? A saved key is kept for the " +
                "address it was typed for.",
            done = "Assistant returned to default",
        ) { settings.reset() }
    }

    private fun service() {
        content.addView(sectionTitle("SERVICE"))
        content.addView(muted("Any service that accepts chat completion requests over https. Type its address (such as https://host/v1), the name of a model and your own key."))
        action(settings.address.ifEmpty { "Set the address" }) {
            GitUi.ask(this, "Address", listOf(Triple("https://host/v1", settings.address, false)), "Save") { v ->
                val text = v[0].trim()
                if (text.isEmpty() || com.whatcode.assistant.Endpoint.parse(text) != null) {
                    settings.address = text
                    render()
                } else {
                    GitUi.toast(this, "Type an https address, such as https://host/v1.")
                }
            }
        }
        action(settings.model.ifEmpty { "Set the model" }) {
            GitUi.ask(this, "Model", listOf(Triple("Name of the model", settings.model, false)), "Save") { v ->
                val text = v[0].trim()
                if (text.isEmpty() || AssistantSettings.isModel(text)) {
                    settings.model = text
                    render()
                } else {
                    GitUi.toast(this, "A model name has no spaces and at most ${AssistantSettings.MAX_MODEL} characters.")
                }
            }
        }
        if (settings.address.isNotEmpty()) content.addView(muted("The key is kept for this address only. Changing the address means typing the key again."))

        numberRow(
            "Most text sent", settings.maxChars, AssistantSettings.CHARS_PRESETS,
            AssistantSettings.CHARS_RANGE.first, AssistantSettings.CHARS_RANGE.last,
            show = { String.format("%,d characters", it) },
            note = "Longer selections and diffs are cut, and what is left out is said in the text shown before sending.",
        ) { settings.maxChars = it }

        content.addView(sectionTitle("KEY"))
        val saved = settings.key() != null
        content.addView(muted(if (saved) "A key is saved." else "No key is saved."))
        action(if (saved) "Replace the key" else "Add a key") {
            if (settings.address.isEmpty()) return@action GitUi.toast(this, "Set the address first.")
            GitUi.ask(this, "Key", listOf(Triple("Key", "", true)), "Save") { v ->
                try {
                    if (!settings.setKey(v[0])) GitUi.toast(this, "Set the address first.")
                } catch (e: Exception) {
                    ErrorLog.log(applicationContext, "Saving the assistant's key", e)
                    GitUi.toast(this, "The key could not be saved.")
                }
                render()
            }
        }
        if (saved) action("Remove the key") {
            settings.setKey(null)
            render()
        }
        content.addView(muted("The key is locked with the Android Keystore and left out of backups and settings exports."))
    }

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run).apply { isAllCaps = false },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )
}
