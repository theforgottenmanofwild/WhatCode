# Tabs

Tabs let you keep several files open at once and switch between them without losing your place, and the app can bring them back the next time you start it.

## The tab bar

The tab bar sits under the top bar and shows once **two or more files** are open. Each tab has the file name and a **×** to close it.

- Tap a tab to show that file. Every tab keeps its own cursor, scroll position and undo history, so you pick up exactly where you left off.
- A dot before the name means the file has unsaved changes. While the tab bar shows, the dot is only on the tab; with one file open it is beside the name in the top bar.
- Long-press a tab to open a small menu: **Close**, **Close others** (only when more than one file is open), **Open in split view** (on wide screens when **Split view** is on) and **Close all**. **Close other files** and **Close all files** are also in the [command palette](./09-command-palette.md).
- Screen readers announce each tab as `"<name>, tab N of M"`, or `"<name>, tab N of M, unsaved changes"` when it has unsaved edits (see [Accessibility](../07-reference/03-accessibility.md)).

## Opening and closing files

- **Open**, **Find file**, and tapping a file in the sidebar add a tab for that file. A file that is already open is not opened twice: its tab is shown instead.
- **New** opens a blank, untitled file in a new tab. If the file you are looking at is already blank and untouched, nothing happens.
- A blank, untouched file is replaced by the file you open, so you do not end up with an empty tab beside it.
- **Close file** in the **⋮** menu closes the tab you are looking at. The last tab to close leaves a blank, untitled file.
- If a tab you are closing has unsaved changes, the editor asks first. For one file that has been saved before, you can **Save**, **Discard** or **Cancel**. In the other cases (a new file, or several tabs at once) it asks whether to discard the changes.
- Leaving the app with Back asks too if any open file has unsaved changes, and names them.

## Shortcuts

With **CTRL** lit on the [key rows](./01-key-rows.md), or on a hardware keyboard (see [Keyboard shortcuts](../07-reference/01-keyboard-shortcuts.md)):

| Shortcut | Action |
| --- | --- |
| **Ctrl+W** | Close the tab |
| **Ctrl+Tab** | Show the next tab, wrapping around at the end |
| **Ctrl+Shift+Tab** | Show the previous tab |
| **Alt+1** to **Alt+8** | Switch directly to tab 1 through 8 (hardware keyboard, when two or more tabs are open) |
| **Alt+9** | Switch to the last tab (hardware keyboard) |

## Settings

Under **Advanced**, **Always show tab bar** keeps the bar with a single file open, and you can set the widest tab name, the tab text size and the indicator height.

Open **⋮ > Settings** and tap **Code editor** under **Tools**, then **Tabs**. Every choice is saved at once.

- **Open files in tabs** is on by default. Turn it off and opening a file replaces the one in the editor, after asking about unsaved changes, and **New** does the same. Tabs that are already open stay in the bar until you close them.
- **Reopen last files** is on by default. When you open the app, the files that were open when you left it come back in their tabs, with the cursor and scroll position where you left them. Local phone tabs are restored first and [Termux](../01-basics/06-termux-files.md) or [server](../01-basics/08-remote-files.md) tabs load afterwards so slow networks do not block the editor (see [Termux and server files](#termux-and-server-files)). The app still starts on the [file explorer](../01-basics/03-file-explorer.md); switch to the code editor to see the tabs. Files that were moved or deleted are skipped, and a message names them. With this off, the app starts on the explorer with no tabs.
- **Return to default** at the bottom of the page puts all of these back to their defaults. It asks you to confirm first.

## Termux and server files

Tabs of files from [Termux files](../01-basics/06-termux-files.md) and [Remote files](../01-basics/08-remote-files.md) come back too, with their cursor and scroll position. They are read after the others, one at a time, so the app does not wait on a slow network and the editor stays usable meanwhile. They are added after the other tabs, so the order can change a little. The tab that was showing is shown again, unless you have already switched to another tab or started typing.

- A file that cannot be read, because it is gone, is not text any more or the connection fails, is left out, and a message names it and says why.
- Termux files need the Termux server to be running. A server file needs its connection to be saved, and to be connected once in Remote files if it asks for its password each time.

## Good to know

- Only files that have a place on your device are remembered. A new file that was never saved with **Save as** is not reopened.
- If the app crashed while reopening your files, it does not try again on the next start, so it cannot get stuck in a loop. It starts on the file explorer and says so. Your files themselves are not affected.
- With **Autosave** on and **Also save when I leave the app** on, leaving the app saves every tab that has unsaved changes and a file to save to, not only the one on screen. See [Autosave](./05-autosave.md).

## Related pages

These are also under **Settings > Tools > Code editor**, each on its own page with its own reset.

### Files and recovery

- **Crash recovery journal** is on by default. It saves a recovery journal in app storage while you edit and offers to restore unsaved edits if the app stopped unexpectedly.
- **Detect external file changes** is on by default. It checks when returning to a tab whether the file changed on disk, and offers to reload or compare it.

### Layout and sidebar

- **Split view on wide screens** is on by default. It lets you open a second tab side by side (read-only) on screens 600 dp or wider, unless you change the width (via **Split view** / **Close split view** in the **⋮** menu, or **Open in split view** on a tab).
- **Keep the sidebar open on wide screens** is on by default. On screens 840 dp or wider, unless you change the width (such as a tablet, an unfolded foldable or a wide window), the sidebar stays beside the editor instead of covering it; toggle it with the menu button or **Ctrl+Alt+B** (see [Files and folders](./03-files-and-folders.md#the-sidebar)).
- **Show bookmarks**, **Show recent files** and **Show storage volumes (SD card / USB)** choose what the file explorer's sidebar lists. All three are on by default.
- Under **Advanced widths** you can set the width that allows split view, the width that docks the sidebar, the docked sidebar's narrowest and widest size, and its share of the window. If the widest is set below the narrowest, the narrowest is used.

### Preview and web view

- **Run JavaScript in HTML preview** is off by default for safety; turn it on to allow scripts in HTML previews.
- **Remember web view console lines** is off by default. Turned on, the lines you type in the [web view console](../03-running-code/02-web-view.md#the-console) are saved on the phone for the up and down arrows next time; turned off, they are erased. They are not part of a backup.
