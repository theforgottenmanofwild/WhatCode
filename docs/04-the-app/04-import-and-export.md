# Import and export

Import and export saves your settings as one JSON file, or as text on the clipboard, and loads them again on this or another device.

## Opening it

Open **⋮ > Settings** and tap **Import and export** under **Backup**.

## What a backup holds

- The **Appearance** choices: Light, Dark or System, the accent color, true black, the editor font, size, line height and margins, the current-line highlight, line numbers, whitespace marks, indent guides, the column ruler, syntax highlighting and every syntax color.
- The **Typing** choices: closing brackets and quotes, smart indentation, closing, splitting and renaming tags, matching, the clipboard options, the indentation, word wrap, the extra keys, the status bar, pinch-to-zoom bounds and the hardware keyboard options.
- The **Tabs** (with crash recovery, external file change checks, split view, HTML preview JavaScript and whether the web view console remembers the lines you type), **Navigation** (with **Code folding**, hex color swatches and clickable links), **Text tools**, **Snippets** (with **Abbreviations** and where the cursor goes after one), **Completion**, **Multiple cursors** and **Autosave** choices.
- Your own snippets, from **Settings > Tools > Code editor > Snippets**. In the file they are a list, one entry for each snippet with its word, name, language and code. A snippet that fails a check (a word with a space, a language the app does not know, code that is too long) is ignored. A backup with no snippets in it leaves yours as they are.
- The **Large files** choices: large file mode, the two sizes, what each turns off, the undo steps kept, the longest line, the wait after typing, the lines colored around the screen, and the large-file viewer options (when to open, word wrap, follow end, line-index chunk size and search cap).
- The **key rows**, including the rows you set for single languages.
- The **File explorer** choices: everything on its **View**, **Sorting**, **Start and navigation**, **Taps**, **Safety**, **Row menu** and **APK files** pages (including archive extraction limits and extract folder), the same View and Sort choices as the explorer's menu, and the start folder you typed.
- The **Language servers** choices: for the servers on this phone, whether each is enabled, its startup timeout, its initialization options and its feature switches, with **Max servers running at once**, **Stop idle servers after**, **Start servers only when needed** and **Work on files outside a project**; the choices for errors, the tap popup, suggestions, signatures, semantic colors, inlay hints, code lens, the project symbol search, the call and type hierarchy, the server steps of expand selection, the folding blocks, breadcrumbs, links in the text and format on save; and for remote servers, which languages are switched on and the `host:port` address of each one's server. A switch that is not on or off, a number outside its range, options that are not a JSON object, and an address that is not `host:port` are ignored. The servers themselves are not part of a backup; install them again on the new phone.
- The **Remote connections**: each saved connection's name, protocol, address, port, user, start folder and which saved key it uses, and the public half of each SSH key. **Passwords, private keys, key passphrases and the servers you trusted are not in a backup**; after importing you type the passwords again, import the private keys again, and trust each server again.
- The **Git** choices: how Pull brings commits in, the lines of context and whether whitespace is ignored in a diff, the diff layout, and the change bars in the editor. Git's own global settings, such as your name and e-mail, are stored in `.gitconfig`.
- The **Terminal** choices: whether the terminal is enabled, backend, shell, new-tab folder, font size, scrollback, cursor style and blink, colors, extra-keys row and custom keys, mouse reporting, bracketed paste, haptic feedback, bell mode, quick panel height and reopen behavior, and session keep-alive duration.
- Whether the app checks for updates by itself.

It does not hold your files, the files in Termux or the Trash kept there, the sorting and hidden files choices of the **Termux files** screen, the lines typed in the web view console, your folder, your open tabs, the folder the explorer showed last, or anything about the last update check.

## Exporting

- **Save to a file** asks where to put `whatcode-settings.json`.
- **Copy to the clipboard** copies the same text, to paste into a message or a note.

The file is plain text. It starts with the app name, the layout of the file (`format`) and the version of the app that made it, and then lists each saved page of settings with its values. Only the settings you have changed are in it; everything else is at its default. You can open it in any text editor and change a value by hand, for example `"font_size": 18`.

## Importing

- **Open a file** picks a JSON file.
- **Paste from the clipboard** reads the text you copied.

Before anything changes, the app checks the text and asks you to confirm. Importing **replaces** the settings on the pages the backup covers: a setting the backup does not mention goes back to its default there, and pages it has nothing for are left alone. Your files and tabs are never touched.

Nothing in the file is trusted blindly. A setting this version does not have, or a value it cannot use (a font size of 500, a color name that does not exist, a key row that is not a list), is ignored, and the dialog and the result on the page say how many entries were ignored. A file that is not valid JSON, is not a WhatCode backup, is too big to be one, or was made by a newer layout of the file is refused with a message, and nothing changes.

This page takes on an imported theme and accent at once, and the editor does when you go back to it.

## Moving to another device

Export on the old device, send the file to the new one, and import it there. A backup made by one version of the app can be read by a later one; settings added since are simply at their defaults, and settings that no longer exist are ignored.
