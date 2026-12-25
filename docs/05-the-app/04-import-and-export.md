# Import and export

Import and export saves your settings, and what your plugins saved, as one zip file, or the settings alone as text on the clipboard, and loads them again on this or another device. For automatic syncing across devices, see [Settings sync](./08-settings-sync.md).

## Opening it

Open **⋮ > Settings** and tap **Import and export** under **Backup**.

## What a backup holds

- The **Appearance** choices: Light, Dark or System, the accent color, true black, the editor font, size, line height and margins, the current-line highlight, line numbers, whitespace marks, indent guides, the column ruler, syntax highlighting and every syntax color.
- The **Typing** choices: closing brackets and quotes, smart indentation, closing, splitting and renaming tags, matching, the clipboard options, the indentation, word wrap and the hardware keyboard shortcuts.
- The **Editor advanced** choices: the undo limits, the pair switches, the language lists, the search limits, whitespace marks, indent guide search, pinch zoom step, the find options and limits, and the word suggestion and snippet limits.
- The advanced choices of the key rows, status bar, tabs, pull to refresh, bookmarks, recent files, Trash clean-up, the terminal and the large-file viewer.
- The advanced choices of language servers, tasks, debugging, layout widths, plugin limits and updates, including **Release channel**.
- The **Bars and chrome** choices (the extra keys, hiding them with a hardware keyboard, the status bar and the current scope), and pinch to zoom with its limits from **Appearance**.
- The **Tabs**, **Layout and sidebar**, **Files and recovery**, **Preview and web view** (including whether the web view console remembers the lines you type), **Navigation** (with **Code folding**, hex color swatches and clickable links), **Text tools**, **Snippets** (with **Abbreviations** and where the cursor goes after one), **Completion**, **Multiple cursors** and **Autosave** choices.
- Your own snippets, from **Settings > Tools > Code editor > Snippets**. In the file they are a list, one entry for each snippet with its word, name, language and code. A snippet that fails a check (a word with a space, a language the app does not know, code that is too long) is ignored. Exports always include every section (including `"snippets": {}` when empty), and importing a backup clears any section present in the file—so importing a backup with `"snippets": {}` clears your existing snippets. Existing snippets are only left untouched if the `"snippets"` section is omitted from the JSON (such as in an older backup).
- The **Large files** choices: large file mode, the two sizes, what each turns off, the undo steps kept, the longest line, the wait after typing, the lines colored around the screen and the large-file viewer options (**Open in viewer above**, **When opening a file this large**, **Word wrap in the viewer**, **Follow the end of the file (tail)**, **Line index checkpoint interval** and **Search match cap**).
- The **key rows**, including the rows you set for single languages.
- The **File explorer** choices: everything on its **View**, **Sorting**, **Start and navigation**, **Taps**, **Safety**, **Row menu** and **Archives and APKs** pages (including archive extraction limits and default extract folder), the same View and Sort choices as the explorer's menu, and the start folder you typed.
- The **Language servers** choices: for the servers on this phone, whether each is enabled, its startup timeout, its initialization options and its feature switches, with **Max servers running at once**, **Stop idle servers after**, **Start servers only when needed** and **Work on files outside a project**; the choices for errors, the tap popup, suggestions, signatures, semantic colors, inlay hints, code lens, the project symbol search, the call and type hierarchy, the server steps of expand selection, the folding blocks, breadcrumbs, links in the text and format on save; and for remote servers, which languages are switched on and the `host:port` address of each one's server. A switch that is not on or off, a number outside its range, options that are not a JSON object and an address that is not `host:port` are ignored. The servers themselves are not part of a backup; install them again on the new phone. See [Language servers](../02-editing/07-language-servers.md).
- The **Language servers on a server** choices: for each saved SSH connection, which language servers are switched on and any custom launch commands configured under **Settings > Tools > Remote connections > Language servers on a server**.
- The **Remote connections**: each saved connection's name, protocol, address, port, user, start folder and which saved key it uses, and the public half of each SSH key. **Passwords, private keys, key passphrases and trusted server identities are not in a backup**; after importing you type the passwords again, import the private keys again and trust each server again. See [Remote files](../01-basics/08-remote-files.md).
- The **Git** choices: how Pull brings commits in, the lines of context and whether whitespace is ignored in a diff, the diff layout and the change bars in the editor. Git's own global settings, such as your name and e-mail, are stored in `.gitconfig`.
- The **GitHub and GitLab** choices: the **Use GitHub and GitLab** switch and the **GitLab address** only. **GitHub and GitLab tokens are excluded** and stay on this device. See [Pull requests and CI](../04-online-tools/01-pull-requests-and-ci.md).
- The **Assistant** choices: the **Use the assistant** switch, the service address, the model name and the **Most text sent** character limit. **Your API key is excluded** and stays on this device. See [Assistant](../04-online-tools/02-assistant.md).
- The **Terminal** choices: whether the terminal is enabled, backend, shell, new-tab folder, font size, scrollback, cursor style and blink, colors, extra-keys row and custom keys, mouse reporting, bracketed paste, haptic feedback, bell mode, quick panel height and reopen behavior, session keep-alive duration and **Keep running in the background**.
- The **Settings sync** switch (**Keep settings in step**). Your chosen sync folder or file stays on each device; see [Settings sync](./08-settings-sync.md).
- Whether the app checks for updates by itself.
- What your [plugins](../06-plugins/01-using-plugins.md) saved: each plugin's own settings and the data it keeps in its storage. This is only in the zip file, not in the text on the clipboard.

It does not hold the plugins themselves, what you allowed them to do or the secrets they keep (install the plugins again and review them again), your files, the files in Termux or the Trash kept there, the sorting and hidden files choices of the **Termux files** screen, the lines typed in the web view console, your open tabs, the folder the explorer showed last, anything about the last update check, your chosen sync location or any saved secrets (passwords, SSH private keys, passphrases, trusted server identities, GitHub/GitLab tokens and Assistant API key).

## Exporting

- **Save to a file** asks where to put `whatcode-settings.zip`.
- **Copy to the clipboard** copies the app's settings as text, to paste into a message or a note. It leaves out what plugins saved.

The zip file holds `settings.json` and, for each plugin that saved something, `plugins/<plugin id>.json`. The settings are plain text that you can open in any text editor. They start with the app name, the layout of the file (`format`) and the version of the app that made it, and then list each saved page of settings with its values. Only the settings you have changed are in it; everything else is at its default. You can open it in any text editor and change a value by hand, for example `"font_size": 18`.

## Importing

- **Open a file** picks a zip file. A file that is only the JSON text, as older versions saved it, is still read.
- **Paste from the clipboard** reads the text you copied.

Before anything changes, the app checks the text and asks you to confirm. Importing **replaces** the settings on the pages the backup covers: a setting the backup does not mention goes back to its default there, and pages it has nothing for are left alone. Your files and tabs are never touched.

A backup that holds plugin data also replaces the settings and data of the plugins that are installed here, and the dialog says how many. Data for a plugin that is not installed is kept until you install it. A file that is cut short is refused rather than taken as a backup with fewer plugins.

If an imported backup changes a saved remote connection's address, port or protocol (or adds or removes a connection), any saved password and trusted host identity on this device for that connection are forgotten so saved credentials are never sent to a different server.

Nothing in the file is trusted blindly. A setting this version does not have, or a value it cannot use (a font size of 500, a color name that does not exist, a key row that is not a list), is ignored, and the dialog and the result on the page say how many entries were ignored. A file that is not valid JSON, is not a WhatCode backup, is too big to be one or was made by a newer layout of the file is refused with a message, and nothing changes.

This page takes on an imported theme and accent at once, and the editor does when you go back to it.

## Moving to another device

Export on the old device, send the file to the new one and import it there. A backup made by one version of the app can be read by a later one; settings added since are simply at their defaults, and settings that no longer exist are ignored.

To keep settings in step automatically across devices through a shared folder or file, use [Settings sync](./08-settings-sync.md).
