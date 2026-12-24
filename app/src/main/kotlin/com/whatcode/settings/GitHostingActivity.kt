package com.whatcode.settings

import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.ErrorLog
import com.whatcode.git.GitUi
import com.whatcode.hosting.HostProject
import com.whatcode.hosting.Provider
import com.whatcode.hosting.hostSettings
import com.whatcode.ui.SettingsPage

/** Settings > Tools > GitHub and GitLab: the switch, the GitLab address and the two tokens. */
class GitHostingActivity : SettingsPage("GitHub and GitLab") {

    private val settings by lazy { hostSettings(this) }

    override fun render() {
        content.removeAllViews()
        switchRow(
            "Use GitHub and GitLab", settings.enabled,
            "Pull requests, merge requests and CI. When it is off, nothing is sent to either service.",
        ) {
            settings.enabled = it
            render()
        }
        if (settings.enabled) services()

        defaultsSection(
            question = "Turn GitHub and GitLab off and go back to gitlab.com? Saved tokens are kept; remove them with Remove the token.",
            done = "GitHub and GitLab returned to default",
        ) { settings.reset() }
    }

    private fun services() {
        content.addView(sectionTitle("GITLAB ADDRESS"))
        content.addView(muted("Change it for a GitLab of your own. Its token has to be typed again after a change."))
        action(settings.gitlabHost) {
            GitUi.ask(this, "GitLab address", listOf(Triple("gitlab.com", settings.gitlabHost, false)), "Save") { v ->
                val host = v[0].trim().removePrefix("https://").trimEnd('/').lowercase()
                if (host.isEmpty() || HostProject.isHost(host)) {
                    settings.gitlabHost = host.ifEmpty { HostProject.GITLAB_DEFAULT }
                    render()
                } else {
                    GitUi.toast(this, "Type only the name of the server, such as gitlab.example.org.")
                }
            }
        }

        token(Provider.GITHUB, "A fine-grained token with pull requests (read and write), contents, checks and commit statuses (read).")
        token(Provider.GITLAB, "A personal access token with the api scope.")
        content.addView(muted("Tokens are locked with the Android Keystore and left out of backups and settings exports."))
    }

    private fun token(provider: Provider, about: String) {
        content.addView(sectionTitle("${provider.label.uppercase()} TOKEN"))
        content.addView(muted(about))
        val saved = settings.token(provider) != null
        content.addView(muted(if (saved) "A token is saved." else "No token is saved."))
        action(if (saved) "Replace the token" else "Add a token") {
            GitUi.ask(this, "${provider.label} token", listOf(Triple("Token", "", true)), "Save") { v ->
                try {
                    settings.setToken(provider, v[0])
                } catch (e: Exception) {
                    ErrorLog.log(applicationContext, "Saving a token", e)
                    GitUi.toast(this, "The token could not be saved.")
                }
                render()
            }
        }
        if (saved) action("Remove the token") {
            settings.setToken(provider, null)
            render()
        }
    }

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run).apply { isAllCaps = false },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )
}
