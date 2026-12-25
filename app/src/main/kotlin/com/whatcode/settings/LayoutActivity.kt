package com.whatcode.settings

import com.whatcode.explorer.ExplorerSettings
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Code editor > Layout and sidebar: split view, the docked sidebar and what the explorer's sidebar lists. */
class LayoutActivity : SettingsPage("Layout and sidebar") {

    private val settings by lazy { EditorSettings(this) }
    private val explorer by lazy { ExplorerSettings(this) }

    override fun render() {
        content.removeAllViews()
        content.addView(sectionTitle("WIDE SCREENS"))
        switchRow(
            "Split view on wide screens", settings.splitView,
            note = "Shows a second tab side by side on tablets or wide landscape screens.",
        ) { settings.splitView = it }
        switchRow(
            "Keep the sidebar open on wide screens", settings.dockSidebar,
            note = "On a tablet, an unfolded foldable or a wide window, the sidebar stays beside the editor instead of " +
                "covering it. The menu button hides and shows it.",
        ) { settings.dockSidebar = it }

        content.addView(sectionTitle("ADVANCED WIDTHS"))
        tweakRows(Tweaks.Group.LAYOUT)

        content.addView(sectionTitle("FILE EXPLORER SIDEBAR"))
        switchRow("Show bookmarks", explorer.showBookmarks) { explorer.showBookmarks = it }
        switchRow("Show recent files", explorer.showRecentFiles) { explorer.showRecentFiles = it }
        switchRow("Show storage volumes (SD card / USB)", explorer.showStorageRoots) { explorer.showStorageRoots = it }

        defaultsSection(
            "Turn split view and the docked sidebar back on, put the advanced widths back, and show bookmarks, recent files and storage volumes?",
            "Layout and sidebar returned to default",
        ) {
            settings.resetLayout()
            explorer.resetSidebar()
            TweakSettings(this).reset(Tweaks.Group.LAYOUT)
        }
    }
}
