package com.whatcode.settings

import android.content.Intent
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.git.GitUi
import com.whatcode.lsp.LspCatalog
import com.whatcode.remote.RemoteConnection
import com.whatcode.remote.remoteDevSettings
import com.whatcode.remote.remoteStore
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Remote connections > Language servers on a server: which servers are started on a server over SSH. */
class RemoteServersActivity : SettingsPage("Language servers on a server") {

    private val settings by lazy { remoteDevSettings(this) }
    private val store by lazy { remoteStore(this) }
    private var chosen: String? = null

    override fun render() {
        content.removeAllViews()
        content.addView(
            muted(
                "A language server can run on the server you edit files on, so it sees the whole project there. It is started " +
                    "over SSH when you open one of its files, in the project folder, and only for a server you switch on here. " +
                    "The program has to be installed on the server and be on its login path; nothing is installed for you.",
            ),
        )
        content.addView(
            wide("Servers at an address (TCP)  \u203a") {
                startActivity(Intent(this, LspActivity::class.java).putExtra(LspActivity.EXTRA_PART, LspActivity.Part.REMOTE.name))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, 0) },
        )
        val ssh = store.connections().filter { it.protocol.usesSsh }
        if (ssh.isEmpty()) {
            content.addView(muted("No SFTP or SSH connection is saved yet.").apply { setPadding(0, dp(12), 0, 0) })
            return
        }
        val current = ssh.firstOrNull { it.id == chosen } ?: ssh.first()
        chosen = current.id
        content.addView(sectionTitle("CONNECTION"))
        choices(ssh, current, { "${it.name}  ·  ${RemoteConnection.summary(it)}" }) {
            chosen = it.id
            cancelReset()
            render()
        }
        content.addView(sectionTitle("SERVERS ON ${current.name.uppercase()}"))
        for (def in LspCatalog.remote) {
            val on = settings.serverOn(current.id, def.id)
            switchRow(def.spec.name, on, def.description.ifEmpty { null }) {
                settings.setServerOn(current.id, def.id, it)
                render()
            }
            if (on) {
                val typed = settings.command(current.id, def.id)
                content.addView(
                    wide("Command: " + typed.ifEmpty { def.launch.joinToString(" ") }) { askCommand(current, def.id, def.launch.joinToString(" "), typed) }
                        .apply { isAllCaps = false },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(2), 0, dp(6)) },
                )
            }
        }

        defaultsSection(
            question = "Switch off every server on ${current.name} and forget the commands typed for it? Other connections are not changed.",
            done = "Servers on ${current.name} returned to default",
        ) { settings.reset(current.id, LspCatalog.remote.map { it.id }) }
    }

    private fun askCommand(c: RemoteConnection, serverId: String, usual: String, typed: String) {
        GitUi.ask(
            this, "Command on ${c.name}", listOf(Triple(usual, typed, false)), "Save",
            "Leave it empty for the usual command. It runs in the project folder, through the login shell of the server, and must speak the language server protocol on standard input and output.",
        ) { v ->
            if (settings.setCommand(c.id, serverId, v[0])) render()
            else GitUi.toast(this, "Type the command on one line, up to 300 characters.")
        }
    }
}
