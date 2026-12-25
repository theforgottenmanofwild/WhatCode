# Files and folders

Opening, saving and closing files in the editor, and working with a whole folder. To browse the files on your phone, see the [file explorer](../01-basics/03-file-explorer.md).

## Working with files

**New** opens a blank, untitled text file in a new tab. See [Tabs](./06-tabs.md).

**Open** shows Android's file picker. Pick any file, and the editor reads it as text in a new tab. The app asks Android to remember access, so the file can be saved again later. A file that is already open is shown instead of being opened twice. **Recent files** in the **⋮** menu reopens files you opened recently.

**Save** writes the file back to where it came from. For a new file it behaves like **Save as**.

**Save as** asks where to save and what to call the file. The file name decides which language is used for highlighting.

**Close file** closes the current tab. If it was the only one, an empty, untitled editor is left.

If you close a tab with unsaved changes, or press Back to leave the app while any open file has unsaved changes, the editor asks first. With **Settings > Tools > Code editor > Tabs > Open files in tabs** turned off, **New** and **Open** replace the file in the editor instead of adding a tab, and ask about unsaved changes the same way.

The files that are open when you leave the app are opened again the next time you start it, unless you turn off **Reopen last files**. See [Tabs](./06-tabs.md#settings).

## Working with a folder

**Open folder** asks Android for a folder. The app remembers it, so it is still open the next time you start, and it can only see that folder and what is inside it.

**Files** lists what is in the opened folder, folders first. Tap a folder to go into it, **..** to go back up, or a file to open it. The list stays where you left it until you open a different folder.

**Find file** searches the opened folder and every folder below it, however deep. Type part of a file name or path (several words must all match) and tap a result to open it. The first search reads the whole folder, and results appear while it is still going. Tap **Rescan** after files have been added or removed outside the app.

Files opened this way can be saved back with **Save**.

### A folder on a server or in Termux

The editor's folder can also be a folder of Termux or on a server, not only one on the phone. Choose **Open in code editor** in the row menu of a folder in the [file explorer](../01-basics/03-file-explorer.md#working-with-files-and-folders) or in [Termux files](../01-basics/06-termux-files.md), or **Open folder** or **Open in code editor** in [Remote files](../01-basics/08-remote-files.md#opening-a-folder-in-the-editor). The folder opens in the sidebar's **Files** tree and is remembered for the next start.

A file you tap in the tree opens as a normal tab and **Save** writes it back to the same place, with the same check for a change made meanwhile. What is different from a folder on the phone:

- **Run** works only in a folder on the phone (and **Git** works in folders on the phone and Termux folders, not on remote servers).
- **Search in files** works only in a folder on the phone; in the others it says so.
- **Find file** is off for a folder on a server, because reading a whole server is slow. Browse it in the tree instead.
- The tree cannot ask for a password or a trust question. Connect once in Remote files first, even for a connection that asks for its password each time, then tap **Refresh**.

## The sidebar

On screens 840 dp or wider by default (such as tablets, unfolded foldables or wide windows), the sidebar stays docked beside the editor instead of sliding over it when **Settings > Tools > Code editor > Layout and sidebar > Keep the sidebar open on wide screens** is on (it is on by default). Tap the three-bar button at the top left (or press **Ctrl+Alt+B**) to show or hide it. On narrower screens, the three-bar button slides the sidebar over the editor; tap outside it or press Back to close it.

A narrow strip of icons on the sidebar's left edge switches between five built-in panels — **Files** (**Ctrl+Alt+E**), **Search in files** (**Ctrl+Alt+F**), **Run and terminal**, **Git** (**Ctrl+Alt+G**, see [Git](../01-basics/07-git.md)) and **Find plugins** — plus any panels added by active plugins. The **<** at the top of the strip brings in four other options — **File explorer**, **Code editor**, **Terminal** (when enabled) and **Plugins** — that switch between the explorer, the editor, the [terminal](../01-basics/05-terminal.md) and [plugins](../06-plugins/01-using-plugins.md). The **×** at the top of these options goes back to the editor's panels. See [File explorer](../01-basics/03-file-explorer.md#going-to-the-editor-and-back).

**Files** shows the opened folder as a tree. Folders have a folder icon, text files a page with lines of text, and other files their own icon, such as **GO**, **JS**, **PY**, `<>` for HTML or `{}` for JSON. Tap a folder to open or close it, or a file to open it. The file that is open now is highlighted. **Refresh** reads the folder again. With no folder open, the panel has an **Open folder** button.

**Search in files** searches file names and text across the opened local folder in the background, with **aA** (match case), **a-z** (whole word) and **.\*** (regular expression) toggles, **Stop** to halt and keep partial results, and a collapsible **Replace and filters** section for include/exclude globs, **Preview replace** and **Undo last replace**. See [Searching and replacing in a folder](./02-find-and-replace.md#searching-and-replacing-in-a-folder).

**Run and terminal** (the terminal icon) runs the open file, opens the terminal, shows saved project **TASKS** (for running tasks, viewing task output, checking task problems and editing `.whatcode/tasks.json`; see [Project tasks](../03-running-code/04-project-tasks.md)) and lists the tools of the file's project, such as installing packages, building and testing. See [Project tools](../03-running-code/03-project-tools.md).

## Opening files from other apps

WhatCode appears in the **Open with** list for files that Android reports as text. If a file manager does not offer it for a particular file, open the app and use **Open** instead.
