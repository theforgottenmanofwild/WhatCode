# Troubleshooting

Quick answers for the problems people meet most. Each one points to the page with the full story. Problems with **Run** have their own page: [Run troubleshooting](../03-running-code/05-run-troubleshooting.md).

## Problems with files

### The file explorer is empty or does not show a folder

The explorer needs **All files access** to show the folders on the phone's storage. It asks the first time you open a folder that needs it. If you said no, allow it for WhatCode in Android's settings (the app's page under **Apps**, in its permissions or special access), then open the folder again. See [Getting started](../01-basics/01-getting-started.md#requirements).

### A file will not save

- A file you opened with **Open** is saved back to where it came from, because the app asks Android to remember access. If **Save** does not work for such a file, use **Save as** and choose a place. See [Files and folders](../02-editing/03-files-and-folders.md#working-with-files).
- A file opened from the **file explorer** or from a folder opened in the sidebar is saved with **Save** to its own place.
- A file that holds a character its encoding cannot hold asks a question before it is saved; answer it, and save again.

### Files I changed outside the app do not show

Tap **Rescan** in **Find file**, or **Refresh** in the sidebar's **Files** panel. With **Settings > Tools > Code editor > Tabs > Check for external file changes** on, a tab offers to reload when you come back to a file that changed on disk. See [Tabs](../02-editing/06-tabs.md#settings).

### I deleted something by mistake

**Move to Trash** keeps the item in **Trash**, and the **Undo** banner brings it back at once. **Delete** removes it permanently and cannot be undone. See [File explorer](../01-basics/03-file-explorer.md) and [File explorer settings](../04-the-app/05-file-explorer-settings.md).

### Extract stops, or says there is not enough room

Extracting checks the free space first, and stops an archive that unpacks to far more than its size. **Cancel** leaves no half-written file. See [APK files](../01-basics/04-apk-files.md).

## Problems with editing

### Tab does not insert a tab, or expands a word

After a snippet word or an HTML or CSS abbreviation, **TAB** puts the code in instead of indenting. To turn that off, switch off **Expand with Tab** in **Settings > Tools > Code editor > Snippets**. See [Snippets](../01-basics/02-using-the-editor.md#snippets).

### The extra keys are gone

With a hardware keyboard connected, the two key rows are hidden because the keyboard has those keys. They come back when it is removed. To keep them showing, turn off **Settings > Tools > Code editor > Typing > Hide the extra keys**. See [Using the editor](../01-basics/02-using-the-editor.md).

### The symbol keys changed

With **Change keys by language** on, the symbols follow the language of the open file. Turn it off in the **Key Editor** to use one layout everywhere. See [Keys by language](../02-editing/01-key-rows.md#keys-by-language).

### My settings are back to default

Import the backup you saved: **Settings > Import and export**. See [Import and export](../04-the-app/04-import-and-export.md).

## Problems with the terminal

### The setup stops at a step

With the default **Built-in (Alpine Linux)** backend, tap **Retry** or reinstall Alpine in **Settings > Tools > Terminal**. If you switched to the optional **Termux** backend, the setup stops at the first step that needs you (install Termux from GitHub, allow **Run commands in Termux environment**, or set `allow-external-apps=true` in Termux), and **Settings > Tools > Terminal > Termux status** shows each check with its fix. See [Terminal](../01-basics/05-terminal.md#setting-it-up).

### The terminal says Disconnected

A slim **Disconnected** bar appears when the connection to the server drops, and WhatCode reconnects by itself. Tap **Reconnect** to try at once. If the server will not start, **Settings > Tools > Terminal > Server** shows the last error and has **Restart** and **Reinstall**. See [Terminal](../01-basics/05-terminal.md#staying-connected).

### My shell ended when I left the app

Shells are kept for the time set in **Settings > Tools > Terminal > Sessions** (5 minutes, 30 minutes, 2 hours, never ending them, or a number of seconds you type). Choose the option that never ends them to keep shells until you close them yourself.

### A program opens a window that I cannot see

Programs that open a desktop window of their own (Tkinter, Qt, GTK) are not shown. Programs that show a web page are: see [The web view](../03-running-code/02-web-view.md#programs-that-serve-a-page).

## Problems with Git

### The Git panel asks me to connect, or to update the server

Git runs in Termux through the terminal's server. **Connect to Termux** in the panel turns the terminal on and starts the server. **Update the server** appears when the server running in Termux is older than the one the app ships; it starts it again, which stops programs running in terminal tabs. See [Git](../01-basics/07-git.md#setting-it-up).

### Git is not installed, or the install fails

**Install git** runs the package manager in Termux and shows what it prints. If it fails, open Termux once so it can finish its own setup, tap **Check again**, or run `pkg install git` in the [terminal](../01-basics/05-terminal.md).

### The panel says Termux cannot open the folder

Git needs a folder that Termux can read, so a folder on the phone's shared storage needs Termux's storage access. Run `termux-setup-storage` in Termux, allow it, then tap **Refresh** in the panel.

### Push or pull asks for a password and fails

Most hosts no longer accept an account password; use a personal access token as the password. Turn on **Remember logins** in the Git screen's **Settings** so git keeps it. Remotes that start with `git@` or `ssh://` need OpenSSH and a key in Termux. See [Git](../01-basics/07-git.md).

## Problems with updates

### The update does not install

An update must be signed with the same key as the installed app. If you installed a build that someone else compiled, uninstall it and install an official APK from the [download page](/download). Android also needs **Allow from this source** turned on for WhatCode. See [Updating the app](../04-the-app/02-updating.md#if-the-install-fails).

### A nightly build did not replace my stable one

Android only installs an update with a higher build number. A nightly build always has a higher number than the stable release before it, but a stable build you downloaded last week will not replace a nightly built yesterday. See [Release channels](../04-the-app/01-release-channels.md).

## Still stuck?

Ask on the [Discord server](https://discord.gg/bJxwDj492x), or report a bug or ask for a feature in the Forums on the website.
