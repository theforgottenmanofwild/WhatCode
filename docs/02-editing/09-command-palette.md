# Command palette

The command palette gives you one searchable list for editor actions, settings pages, sidebar panels, tasks, debugging and online tools. Open it from any main screen to jump straight to what you need without digging through menus.

## Opening it

- Tap the command icon in the top bar of the editor, the [file explorer](../01-basics/03-file-explorer.md) or the [terminal](../01-basics/05-terminal.md).
- Press **Ctrl+Shift+P** on a hardware keyboard, or light **CTRL** and **SHFT** on the [key rows](./01-key-rows.md) and tap **P**.

## Searching and running commands

When the input field is empty, up to 20 recently run commands appear at the top (most recent first), followed by the rest of the available commands.

As you type, the palette matches space-separated words fuzzily across command titles: each typed word must match letters in order, with word starts and adjacent letters scoring higher (for example, `gtl` finds **Go to line**). Recent commands also receive a small ranking boost.

- Tap any row to run it, or use **Up** and **Down** arrows and **Enter** on a hardware keyboard.
- If a command acts on an open file and you opened the palette from the file explorer or terminal, the app switches to the editor automatically before running it.

## Categories

Some rows, such as those that open a sidebar panel, show a short category name on the right.

## Hardware shortcut hints

Commands that have a hardware keyboard shortcut display that shortcut on the right side of their row. See [Keyboard shortcuts](../07-reference/01-keyboard-shortcuts.md) for the full list of shortcuts.

## What is listed

- **Menu and editor actions**: everything in the editor's **⋮** menu (**New**, **Open**, **Save**, **Save as**, **Close file**, **Preview**, **Compare with saved**, **Compare with HEAD**, **Read-only**, **Split view**, **Edit keys**, **Open in large-file viewer** and more) as well as key-row and editing shortcuts (**Go to line**, **Go to symbol**, **Text tools**, **Snippets**, **Suggest words**, **Select all**, **Copy**, **Cut**, **Paste**, **Next tab**, **Previous tab**, **Close other files**, **Close all files** and so on).
- **Settings pages**: all 41 Settings sub-pages, listed as **`Settings: ...`** (such as **`Settings: Appearance`**, **`Settings: Key Editor`**, **`Settings: Language servers`** and **`Settings: Update App`**).
- **Sidebar panels and screens**: **Show or hide the sidebar**, **Show the files sidebar**, **Search in files**, **Show the run panel**, **Git**, **Show or hide the terminal panel**, **New terminal tab**, **Go to the file explorer**, **Go to the terminal**, **Go to Termux files**, **Remote files**, **Open the Trash** and **Bookmark this folder** (when the file explorer is showing).
- **Search and replace in files**: **Replace in files** (opens **Search in files** and focuses **Replace with**) and **Undo the last replace in files** (when an undo backup exists). See [Searching and replacing in a folder](./02-find-and-replace.md#searching-and-replacing-in-a-folder).
- **Project tasks**: **`Run task: ...`**, **`Task output: ...`** (for background tasks that have output), **`Edit the project's tasks`** and **`Problems from tasks`** (when tasks have reported problems). See [Project tasks](../03-running-code/04-project-tasks.md).
- **Debugging**: **Debug this file**, **Toggle breakpoint on this line**, **Debugging details**, **Stop debugging**, **Continue debugging**, **Step over**, **Step into** and **Step out of this function** when applicable to the open file or active session. See [Debugging](../03-running-code/05-debugging.md).
- **Language servers**: actions for the active file's language server, such as **Go to definition**, **Find references**, **Quick fix…**, **Show information**, **Rename symbol**, **Format document**, **Symbols in this file**, **Symbols in the project…** and **Next problem**. See [Language servers](./07-language-servers.md).
- **Plugins**: **Settings: Plugins**, the **Find plugins** panel, and the commands that [plugins](../06-plugins/01-using-plugins.md) add, written **`<plugin name>: <command>`**. A plugin with settings also adds **`<plugin name>: Settings`**. A plugin's panel is chosen by its own icon on the sidebar's strip and is not listed.
- **Remote SSH terminal**: **`Terminal on <name>`** when a folder on an SSH connection is open. See [Remote files](../01-basics/08-remote-files.md).
- **Online tools**: **Pull requests and CI** (when a local folder is open), **`Assistant: explain the selection`** and **`Assistant: fix a problem`**. See [Pull requests and CI](../04-online-tools/01-pull-requests-and-ci.md) and [Assistant](../04-online-tools/02-assistant.md).
