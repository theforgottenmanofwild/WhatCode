package com.whatcode.palette

import android.app.Activity
import android.content.Intent
import com.whatcode.explorer.ExplorerAction
import com.whatcode.explorer.Sidebar
import com.whatcode.explorer.SidebarHost
import com.whatcode.hosting.PullRequestsActivity

/** The palette's commands for moving round the app: the screens, the sidebar's panels and the settings pages. */
class AppCommands(
    private val activity: Activity,
    private val host: SidebarHost,
    private val openPanel: (Sidebar.Panel) -> Unit,
    private val toggleTerminalPanel: () -> Unit,
    private val toggleSidebar: () -> Unit,
    private val folder: () -> String?,
) {

    fun commands(): List<Command> = screens() + settings()

    private fun screens(): List<Command> = buildList {
        add(Command("app.sidebar", "Show or hide the sidebar", needsEditor = true, category = "View", run = toggleSidebar))
        for (panel in Sidebar.Panel.values()) panelCommand(panel)?.let { add(it) }
        if (host.terminalEnabled()) {
            add(Command("app.terminalpanel", "Show or hide the terminal panel", "Ctrl+`", true, "View", toggleTerminalPanel))
            add(Command("app.newterminal", "New terminal tab", needsEditor = !host.terminalShowing()) { host.newTerminalTab() })
        }
        add(Command("app.remote", "Remote files") { host.showRemoteFiles() })
        folder()?.let { cwd -> add(Command("app.pulls", "Pull requests and CI") { PullRequestsActivity.open(activity, cwd) }) }
        add(Command("app.trash", "Open the Trash") {
            host.showExplorer()
            host.explorerAction(ExplorerAction.TRASH)
        })
        if (host.explorerShowing()) {
            add(Command("app.bookmarkfolder", "Bookmark this folder") { host.explorerAction(ExplorerAction.BOOKMARK_CURRENT) })
        }
    }

    /** Exhaustive, so that a new panel does not compile until it has a command (or is left out on purpose). */
    private fun panelCommand(panel: Sidebar.Panel): Command? {
        fun side(title: String) = Command("panel.${panel.name}", title, needsEditor = true, category = "View") { openPanel(panel) }
        return when (panel) {
            Sidebar.Panel.FILES -> side("Show the files sidebar")
            Sidebar.Panel.SEARCH -> side("Search in files")
            Sidebar.Panel.RUN -> side("Show the run panel")
            Sidebar.Panel.GIT -> side("Git")
            Sidebar.Panel.REGISTRY -> side("Find plugins")
            Sidebar.Panel.EXPLORER -> Command("panel.EXPLORER", "Go to the file explorer") { host.showExplorer() }
            Sidebar.Panel.TERMINAL ->
                if (host.terminalEnabled()) Command("panel.TERMINAL", "Go to the terminal") { host.showTerminal() } else null
            Sidebar.Panel.TERMUX -> Command("panel.TERMUX", "Go to Termux files") { host.showTermuxFiles() }
            // The panels of plugins are chosen by their own icons; they come and go with the plugins.
            Sidebar.Panel.PLUGIN -> null
        }
    }

    private fun settings(): List<Command> = SettingsPages.ALL.map { (page, title) ->
        Command("settings$page", "Settings: $title") {
            activity.startActivity(Intent().setClassName(activity, "com.whatcode$page"))
        }
    }
}
