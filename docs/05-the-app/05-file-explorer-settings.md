# File explorer settings

The file explorer has its own settings: how the list looks, its order, where it starts, how you move between folders and what a tap does.

## Opening them

Open **Settings** (from the explorer's menu, or **⋮ > Settings** in the editor) and tap **File explorer** under **Tools**. It has seven pages. Every choice is saved as soon as you make it, and the explorer shows it when you go back to it; nothing needs a restart. Each page has a **Return to default** button at the bottom that puts that page's choices back as they were when the app was installed, after asking.

The **View** and **Sort** choices in [the explorer's menu](../01-basics/03-file-explorer.md#the-menu) and on these pages are the same settings: change one in either place and the other shows it.

## View

- **Layout**: **Detailed** (the name with a line under it), **Compact** (the name alone, in thinner rows) or **Grid** (tiles).
- **List style**: **Tree** (as at first) has an arrow on each folder that opens it in place, rounded folders, the date and size or item count under each name, and lines between rows. It always counts what folders hold. **Classic** is the older list. Archives, search results and the Grid layout do not open folders in place, and the Termux and server screens keep the classic rows.
- **Row height**: **Roomy**, **Normal** or **Dense**, for the Detailed and Compact layouts.
- **Tile size**: **Small**, **Medium** or **Large**, for the Grid layout. Bigger tiles mean fewer in a row.
- **Show the size** and **Show the date** choose what is in the line under a file's name in the Detailed layout.
- **Show how many items a folder holds** puts the count, such as `12 items`, under each folder's name. It is off at first, because each folder in the list has to be read for it, which can take a moment in a folder that holds many folders.
- **Show file extensions**: off shows `notes.txt` as `notes`. Folders, and names that start with a dot such as `.gitignore`, are always shown in full.
- **Show file icons**: off shows the same plain icon for every file, instead of one per type.
- **Dates**: **How long ago** (`Just now`, `5 min ago`, `3 h ago`, `Yesterday, 14:05`, `4 days ago`, and the date for anything older than a week) or **Date and time** (`12 Mar 2026, 14:05`).
- **Time**: **As the phone is set**, **12-hour** (`2:05 PM`) or **24-hour** (`14:05`).
- **Sizes**: **1 KB is 1024 bytes** (as at first) or **1 kB is 1000 bytes** (as the phone's own storage settings count).

## Sorting

- **Sort by**: **Name**, **Size**, **Date** or **Type** (the ending of the name, such as `.kt`). What the chosen order cannot tell apart is put in order by name.
- **Direction**: **Ascending** (A to Z, oldest and smallest first) or **Descending** (Z to A, newest and biggest first).
- **Folders first**: on keeps folders above files whichever way the list is turned; off mixes them in.
- **Read numbers as numbers**: on puts `file2` before `file10`; off reads digits one at a time, so `file10` comes first.
- **Ignore capital letters**: on puts `apple`, `Banana` and `cherry` in that order; off puts names that start with a capital first.
- **Show hidden files**: files and folders whose names start with a dot. It is the same switch as **Hidden** in the menu.
- **Remember sort per folder**: saves separate sort field, direction and hidden-file settings for each folder you open.

**Advanced** on the **View** page sets how far pull to refresh drags, and how many bookmarks (50) and recent files (20) are kept. **Safety** can delete Trash items for good after a number of days, or oldest first past a total size. Both are off (0) until you set them, and are checked when the file explorer starts.

## Start and navigation

What the explorer's sidebar lists is chosen in **Settings > Tools > Code editor > Layout and sidebar**.

- **Start in**: where the explorer opens when the app starts. **Phone storage** (as at first), **The last folder** it showed, or **A folder I choose**. For the last one, type the folder's full path in the box (it starts with `/`, for example `/storage/emulated/0/Projects`) and tap **Use this folder**, or tap **Use the last folder shown**. A path that is not a folder is not accepted. If the folder is gone when the app starts, the explorer opens **Phone storage** instead.
- **Type a path in the path bar**: the folder’s name at the top offers **Type a path…**. See [The list](../01-basics/03-file-explorer.md#the-list).
- **Pull down to refresh**: pulling the top of the list down and letting go reads the folder again.
- **Back goes up a folder**: on, Back goes up one folder and leaves the app only from the top of the path. Off, Back leaves the app from any folder.

## Taps

- **Show the ⋮ button on rows**: off (as at first) leaves the rows without the button.
- **Pressing and holding a row**: **Open the row menu** (as at first) opens the menu of that row. **Start selecting** picks the row and lets you tap more; see [Selecting several](../01-basics/03-file-explorer.md#selecting-several).
- **Tapping a text file**: **Open it in the code editor** (as at first), or **Ask what to do**, which offers **In the code editor** and **With another app**.
- **Tapping a file that isn't text**, such as an image, a zip or an app: **Say that it isn't text** (as at first), or **Open it with another app**, which shows Android's list of the apps that can open it.

When a file goes to another app, that app is given the right to read that one file, and nothing else. It cannot change it. If no app on the phone can open it, a message says so.

## Safety

- **Ask before deleting**: on (as at first) asks before a file or folder is deleted or moved to Trash. Off acts at once.
- **Empty Trash**: permanently clears everything currently in Trash, on every storage.
- **When a name is taken**: what **Paste here** does when the folder already has the same name. **Ask each time** (as at first), **Keep both, adding a number to the new one**, **Replace the one that is there** or **Skip it**.

**Move to Trash** and **Delete** are two separate actions in the row menu: **Move to Trash** keeps the item so **Undo** or **Trash** can bring it back, and **Delete** removes it permanently. Each storage volume keeps its own hidden `.WhatCodeTrash` folder at its top, so moving to Trash is instant; the app keeps a private one for anything that is on no volume.

## Row menu

Each action of the menu of a row has a switch and two arrows: **Rename**, **Copy**, **Move**, **Delete**, **Move to Trash**, **Share**, **Properties**, **Copy path**, **Open with**, **Open in code editor**, **Open in large-file viewer**, **Hex viewer**, **Bookmark**, **Compress to \*.zip**, **Compress to \*.7z**, **Compress…**, **APK info**, **Install**, **Browse contents** and **Extract**. A switch that is off hides the action, and the arrows move it up or down. The last action that is on can't be turned off, so the menu is never empty. **Share**, **Open with**, **Open in large-file viewer** and **Hex viewer** are for files only, **Open in code editor** is for folders only, **APK info** and **Install** appear only on `.apk` files, and **Browse contents** and **Extract** appear on archives (see [APK files](../01-basics/04-apk-files.md#browsing-and-extracting-archives) for the ones that open). A menu saved before **Compress to \*.zip**, **Compress to \*.7z** or **Open in code editor** existed gets them at the end.

The same order is used for the **Actions** of a selection, which only has the actions that work on many things.

## Archives and APKs

- **Tapping an APK**: **Ask what to do (show options)** (default, shows **Info**, **Install**, **Browse contents**, **Extract** and **Share**), **Show APK info**, **Start installing** or **Browse archive contents**.
- **Ask before installing**: shows package details and any comparison warnings before starting Android's installer.
- **After installing**: **Ask after installing** (default), **Delete automatically** or **Always keep the file**.
- **Warn on downgrade** and **Warn on different signature**: highlight downgrade and certificate warnings when comparing against an installed app.
- **Compute SHA-256 hash** and **Compute MD5 hash**: turn file checksum calculation on or off in **APK info**.
- **Show app icon and name on APK rows** and **APK icon cache limit**: read each APK's icon and app name in the background, kept in a bounded cache (1 to 32 MB, 4 MB by default).
- **Show Latest build shortcut in sidebar**: pins the newest APK under `app/build/outputs/apk/` or `build/outputs/apk/` at the top of the **Files** sidebar panel. See [Latest build shortcut](../01-basics/04-apk-files.md#latest-build-shortcut).
- **Default extract folder**, **Archive size limit** and **Archive entry limit** (both **No limit** by default): control where archives extract by default and an optional fixed ceiling. A zip bomb is caught by how much an archive unpacks compared with its size, and extraction stops before it starts if the disk does not have room, so a big project with thousands of files extracts normally. The folder has to be a full path, such as `/storage/emulated/0/Extracted`; one that does not exist yet is made when you extract.

## In a backup

All of these settings are in a settings backup (see [Import and export](./04-import-and-export.md) and [Settings sync](./08-settings-sync.md)), including the start folder you typed. The folder the explorer showed last is not, as it belongs to this phone.
