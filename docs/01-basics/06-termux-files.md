# Termux files

Termux files is a screen for the files and folders inside your active terminal environment — by default, the **built-in Alpine Linux** environment, or **Termux** if you switched to it in **Settings > Tools > Terminal** — which the [file explorer](./03-file-explorer.md) cannot reach directly. It works like the explorer: you browse, open a file in the editor and save it back, and make, rename, copy, move, delete and restore things, with the same row menu.

The list looks like the [file explorer’s](./03-file-explorer.md): the folder’s name at the top (tap it for places, including phone storage and your saved servers), search with kind chips, view and sort, and **⋮**; press and hold a row for its menu. Search here looks only in the folder showing.

Pull down on the list to read the folder again.

It needs the same setup as the [terminal](./05-terminal.md), because `wcterm` (the small server running in that environment) does the listing and the changes. **Termux files** is not in the explorer's menu while the terminal is turned off in **Settings > Tools > Terminal**.

## Opening it

In the file explorer, open the menu and tap **Termux files** under **Storage**, below **Phone storage**. In the editor, go to the explorer first (the **<** at the top of the menu's strip, then **File explorer**). The first time, WhatCode goes through the terminal's [setup](./05-terminal.md#setting-it-up) if that is still to do. The screen keeps the title **Termux files** and starts in the active environment's home folder, and later in the folder you left it in. Back goes up a folder, and from the top (`/`) returns to the screen you came from.

## Looking around

- **Places.** A row of buttons under the title jumps to **Home**, **Programs**, **Temp** and **Root** (`/`).
- **The path.** The folders on the way to the one you are in are written above the list. Tap one to go straight there.
- **The list.** Each line shows the name, and under it the size, when it changed and its permissions. A link also shows where it points, and opens like the folder or file it leads to. The line at the top, `..`, goes up a folder. A line at the bottom of the screen counts the items, and says how many are hidden.
- **Opening a file.** A tap opens the file as text in a tab of the editor, and **Save** writes it back to the same place (see [Editing and saving](#editing-and-saving)). A file of more than 2 MB asks first, and then shows only its first 2 MB in a read-only tab, because saving would cut the rest off. A file that is not text, a program or a picture for instance, is not shown, and neither are devices, pipes and sockets.
- **Touch and hold** a line to start picking it or to open its row menu, as **Pressing and holding a row** in **Settings > Tools > File explorer > Taps** says (see [File explorer settings](../05-the-app/05-file-explorer-settings.md#taps)). The row menu holds the actions chosen in **Settings > Tools > File explorer > Row menu** that fit the terminal environment, in the same order, such as **Rename**, **Copy**, **Move**, **Move to Trash**, **Delete**, **Properties** and **Copy path**. On a folder there is also **Open terminal here**, which opens a terminal tab in that folder, and **Open in code editor**, which makes it the editor's folder (see [As the editor's folder](#as-the-editors-folder)). Actions that belong to the phone's own storage, such as **Share** and **Open with**, are left out.

The **⋮** menu has **Refresh**, **Show hidden files** (on to start with), **Sort by name**, **Sort by size**, **Sort by date**, **Reverse order**, **Copy path**, **Trash**, **Open terminal here**, **New file** and **New folder**. The sorting and hidden files choices are remembered. Pull the list down to read the folder again. What you **Copy** or **Move** can also be pasted [on the phone or on a server](./03-file-explorer.md#between-the-phone-termux-and-servers).

## Changing things

- **New file** and **New folder** are in the **⋮** menu. **New file** asks for a name and offers the same templates as the file explorer (Empty, Kotlin, Java, Python, HTML, CSS, JSON, Markdown or Shell), and a shell script is made runnable.
- **Rename** asks for the new name. A name that is taken is refused, and nothing is replaced.
- **Copy** and **Move** hold what you picked, and a bar above the status line says what waits. Open the folder you want and tap **Paste here**. If a name is already taken, the box **Name already taken** offers **Keep both**, **Replace** and **Skip**, as the explorer does, and a folder cannot be replaced by something inside it. A copy into the folder it came from makes a second one beside it, named `name (1)`.
- **Undo** appears in that bar after a move or a move to the Trash, and puts the things back.
- **Selecting many.** Pick a line by touching and holding it (with **Start selecting** on), then tap more lines to add or drop them. The title says how many are picked, and the **⋮** menu has **Select all**, **Clear selection** and the row-menu actions that work on many things.
- **Move to Trash** puts things in the `.WhatCodeTrash` folder in the environment's home folder and remembers where each came from. **Delete** removes them for good and always asks first. Which one is shown follows **Settings > Tools > File explorer > Row menu** (see [Row menu](../05-the-app/05-file-explorer-settings.md#row-menu)).
- **Trash**, in the **⋮** menu, lists what was deleted and where it was deleted from. Tap an item for **Restore** or **Delete for good**; **Empty Trash** removes everything in it after asking. A restore into a name that is taken keeps both.
- **Properties** shows the path, the kind, the size, when it changed, the permissions and the owner id.

A change that cannot be made, such as a folder the environment may not write to, says why and changes nothing. The environment's home folder, its program folder and the top of the phone cannot be deleted or moved.

## Editing and saving

A file opened from Termux files keeps its location inside the active terminal environment with its tab. Edit it as any file and press **Save**.

- The save is written in pieces to a temporary file next to the real one and put in place only at the end, so a dropped connection never leaves a half-written file where the real one was. The file keeps its permissions, and a save through a link changes the file the link leads to and leaves the link a link. A **Saving** box shows the progress and has **Cancel**; a cancelled save leaves the file as it was.
- **Changed in the environment.** If the file was changed outside the editor after you opened it, the save stops and asks. **Replace** writes your text over it, losing those changes. **Discard mine** throws your edits away and opens the file as it is now. **Save as…** keeps both by saving your text somewhere else.
- **Not sure it was saved.** If the connection drops at the very end of a save, WhatCode cannot know whether the file was replaced. Your text stays in the tab, and **Save again** tries once more.
- A file is only open for editing when saving it would write back exactly what was read. A file that has bytes the editor cannot keep in its encoding, or that was cut at 2 MB, opens read-only and says why.
- Files from the terminal environment that are open when you leave the app come back in their tabs the next time you start it, if the terminal server (`wcterm`) is running. See [Tabs](../02-editing/06-tabs.md#termux-and-server-files).

## As the editor's folder

**Open in code editor** in a folder's row menu shows the editor with that folder in the sidebar's **Files** tree, where a tap on a file opens it as a tab that saves back to the environment, with the same check for external changes. The folder is remembered for the next start. **Git** works there through the terminal server and the environment's `git` (see [Git](./07-git.md)), **Run** does not work in a terminal-environment folder, **Search in files** (with replace) and **Find file** work, and the tree needs the terminal server to be running. See [Files and folders](../02-editing/03-files-and-folders.md#a-folder-on-a-server-or-in-termux).

## What it can see

Everything the active terminal environment can read: its home and program folders, its temporary folder, and the rest of the phone that the environment is allowed to reach. A folder it may not read says so, and the folder you were in stays. A folder with more than 20,000 items shows the first part of it, and says so.

## If it cannot connect

- **WhatCode cannot reach the terminal server** shows **Try again**, which runs the rest of the setup and starts the server.
- **The server in Termux is older than this app** shows **Update the server**, which replaces it with the version the app ships. Updating ends the terminal sessions that are open. When the **Termux** backend is selected, **Settings > Tools > Terminal > Server** does the same with **Update (ends open sessions)**.

The connection is made when the screen shows and ended when you leave it, except while a save or another change is still running, which is finished first. It stays on the phone (`127.0.0.1`), as the terminal's does. See [Permissions and privacy](../07-reference/02-permissions-and-privacy.md) and [Troubleshooting](../07-reference/04-troubleshooting.md).
