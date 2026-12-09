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

Tap the three-bar button at the top left to slide the sidebar over the editor. A narrow strip of icons on its left edge switches between four panels: **Files**, **Search in files**, **Run and terminal** and **Git** (see [Git](../01-basics/07-git.md)). Tap outside the sidebar, or press Back, to close it. The **<** at the top of the strip brings in three other options, **File explorer**, **Code editor** and **Terminal**, that switch between the explorer, the editor and the [terminal](../01-basics/05-terminal.md). See [File explorer](../01-basics/03-file-explorer.md#going-to-the-editor-and-back).

**Files** shows the opened folder as a tree. Folders have a folder icon, text files a page with lines of text, and other files their own icon, such as **GO**, **JS**, **PY**, `<>` for HTML or `{}` for JSON. Tap a folder to open or close it, or a file to open it. The file that is open now is highlighted. **Refresh** reads the folder again. With no folder open, the panel has an **Open folder** button.

**Search in files** looks for text inside every file of the opened folder and the folders below it, and for file names too. Type what to look for and tap **Search** (or the keyboard's search key). The three toggles above the field are **aA** (match case), **a-z** (whole word) and **.\*** (regular expression), and they are remembered. They apply to file names as well as to text.

Results are grouped by file, with the matching lines under each file name, each with its line number and a short piece of the line around the match. Tap a file name to fold or unfold its lines, or tap a line to open the file with the match selected. A file whose name matches has a **File name matches** row that opens it, and shows **name** next to its count. A file with only a name match is listed with just that row.

The search runs in the background, so you can keep using the editor, and results appear while it is still going. While it runs the **Search** button reads **Stop**; tap it to stop and keep what was found so far. Starting a new search, or opening another folder, also stops the old one.

These are not searched: the folders `.git`, `.hg`, `.svn`, `node_modules`, `build`, `dist`, `out`, `target`, `.gradle`, `.idea`, `.next`, `.nuxt`, `__pycache__`, `.cache`, `.venv`, `venv`, `.dart_tool`, `Pods` and `DerivedData`, files larger than 1 MB, and files that are not text, such as images, archives and fonts (their names can still match). At most 1,000 matches are shown, and at most 100 lines of one file. When the limit is reached the status line says so; search for something more specific to see the rest.

**Run and terminal** (the terminal icon) runs the open file, opens the terminal, and lists the tools of the file's project, such as installing its packages, building and testing. See [Project tools](../03-running-code/03-project-tools.md).

## Opening files from other apps

WhatCode appears in the **Open with** list for files that Android reports as text. If a file manager does not offer it for a particular file, open the app and use **Open** instead.
