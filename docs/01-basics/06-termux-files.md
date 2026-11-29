# Termux files

Termux files is a screen that shows the files and folders inside Termux, which the [file explorer](./03-file-explorer.md) cannot reach because they belong to the Termux app. It is read only: you look and open files as text, and nothing in Termux is changed.

It needs the same setup as the [terminal](./05-terminal.md), because the small server that runs in Termux does the listing. **Termux files** is not in the explorer's menu while the terminal is turned off in **Settings > Tools > Terminal**.

## Opening it

In the file explorer, open the menu and tap **Termux files** under **Storage**, below **Phone storage**. In the editor, go to the explorer first (the **<** at the top of the menu's strip, then **File explorer**). The first time, WhatCode goes through the terminal's [setup](./05-terminal.md#setting-it-up) if that is still to do. The screen starts in Termux's home folder, and later in the folder you left it in. Back goes up a folder, and from the top (`/`) returns to the screen you came from.

## Looking around

- **Places.** A row of buttons under the title jumps to **Home**, **Programs**, **Temp** and **Root** (`/`).
- **The path.** The folders on the way to the one you are in are written above the list. Tap one to go straight there.
- **The list.** Each line shows the name, and under it the size, when it changed and its permissions. A link also shows where it points, and opens like the folder or file it leads to. The line at the top, `..`, goes up a folder. A line at the bottom of the screen counts the items, and says how many are hidden.
- **Opening a file.** A tap shows the file as text in a read-only tab of the editor. A file of more than 2 MB asks first, and shows only its first 2 MB. A file that is not text, a program or a picture for instance, is not shown, and neither are devices, pipes and sockets.
- **Touch and hold** a line for **Properties**, **Copy path** and, on a folder, **Open terminal here**, which opens a terminal tab in that folder.

The **⋮** menu has **Refresh**, **Show hidden files** (on to start with), **Sort by name**, **Sort by size**, **Sort by date**, **Reverse order**, **Copy path** and **Open terminal here**. These choices are remembered.

## What it can see

Everything the Termux user can read: Termux's home and program folders, its temporary folder, and the rest of the phone that Termux is allowed to reach. A folder Termux may not read says so, and the folder you were in stays. A folder with more than 20,000 items shows the first part of it, and says so.

## If it cannot connect

- **WhatCode cannot reach the server in Termux** shows **Try again**, which runs the rest of the setup and starts the server.
- **The server in Termux is older than this app** shows **Update the server**, which replaces it with the version the app ships. Updating ends the terminal sessions that are open. **Settings > Tools > Terminal > Server** does the same with **Update**.

The connection is made when the screen shows and ended when you leave it. It stays on the phone (`127.0.0.1`), as the terminal's does. See [Permissions and privacy](../05-reference/02-permissions-and-privacy.md).
