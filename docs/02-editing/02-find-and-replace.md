# Find and replace

Find and replace is a bar above the key rows, not a dialog, so the matches stay highlighted in the text while you step through them and edit.

## Opening and closing

Tap the **Find** key, the magnifying glass (or press **CTRL** then **F**, or **H**), to open the bar. If you had a short piece of text selected on one line, it is filled in for you.

**✕**, the **ESC** key or Back closes the bar and removes the highlighting.

## The bar

The bar opens as one search row. Tap the chevron on the left to show or hide the replace row; **CTRL** then **H** opens the bar with it already shown.

| Row | Field | Buttons |
| --- | --- | --- |
| Search | **Search** field, with the match counter and a chip for each option that is on | chevron: show or hide replace, left arrow: previous match, right arrow: next match, **✕**: close |
| Replace | **Replace** field | replace this match, replace all matches, cog: options |

The replace buttons are drawn as a dashed selection box with an arrow to one box (replace this match) or to a row of three boxes (replace all).

## Searching

- Type in **Search**: every match is highlighted in the text, the current one in orange, and the counter shows which one you are on, such as **3 of 12**. The counter reads **0 of 0** when nothing matches.
- The first match at or after the cursor is selected for you. The list is kept up to date while you edit the text with the bar open.
- The left and right arrows (or the keyboard's search key) step to the previous and next match, wrapping around at the ends.
- If there are more than 3,000 matches, only the first 3,000 are highlighted in the text, but every match still counts and can be stepped to, up to 100,000. The 3,000 can be changed on [Editor advanced](../01-basics/02-using-the-editor.md#editor-advanced). Beyond that, the rest are not counted, and the counter ends with a plus, such as **3 of 100000+**.

## The options

Tap the cog, in the replace row, to open a menu with three checkboxes. Each option that is on shows as a chip in the search field (**Aa**, **\\b**, **.\***), and tapping the chips opens the same menu. The options are remembered the next time.

Opening Find with up to 100 characters of one line selected puts them in **Search**. [Editor advanced](../01-basics/02-using-the-editor.md#editor-advanced) changes the length and can allow several lines.

| Option | Effect |
| --- | --- |
| **Case sensitive** | Off by default, so `Name` also finds `name`. |
| **Whole word** | A match must not touch a letter, digit or underscore on either side, so `cat` does not find `concat`. |
| **Regular expression** | What you type is a regular expression (Java syntax). `^` and `$` match at the start and end of every line. The field says "Search (regex)", and the counter says **bad regex** if what you typed is not valid. Empty matches are ignored. |

## Replacing

- Replace this match: replaces the current match and moves to the next one.
- Replace all: replaces every match in one step, so one undo brings them all back. A message says how many were replaced.
- In plain mode the replacement is inserted exactly as you typed it.
- In regex mode the replacement can use groups such as `$1`, and `\n` and `\t` for a new line and a tab. A backslash before any other character inserts that character, so `\\` gives one backslash.

## In a long text

A text of 200,000 characters or more is searched on another thread, so typing and scrolling stay smooth. So is a search in a shorter text that takes more than a fifth of a second, for example a slow regular expression.

- The counter shows how far the search is, such as **42%**. Touch it to stop the search; it then reads **stopped**.
- Typing in the text clears the matches and searches again a moment after you stop. The result of a search that was overtaken by an edit is thrown away.
- **Replace all** also runs on another thread, with the same percentage. The text is changed only when it is done, in one step, so one undo brings it all back. If the text changed meanwhile, nothing is replaced and a message says so.
- **Replace this match** in a long text moves on to the next match without searching the whole text again. After a change of the text, the list is made again.

## Searching and replacing in a folder

To search or replace across an entire project folder rather than one file, open the **Search in files** panel in [the sidebar](./03-files-and-folders.md#the-sidebar) (the magnifying glass icon), press **Ctrl+Alt+F** (search) or **Ctrl+Alt+R** (replace) on a hardware keyboard, or run **Search in files** or **Replace in files** from the [command palette](./09-command-palette.md).

**Search in files** works only in a folder on your phone. In Termux or remote server folders, it shows a message explaining that it is not available there.

### Searching a folder

Type what to look for in **File names and text** and tap **Search** (or the keyboard's search key). The three toggles above the field are remembered and apply to file names as well as file contents:

| Toggle | Meaning |
| --- | --- |
| **`aA`** | Match case |
| **`a-z`** | Whole word |
| **`.*`** | Regular expression (Java syntax) |

The search runs in the background while you keep editing, and results appear grouped by file as they are found. While a search is running, **Search** changes to **Stop**; tap **Stop** to halt the search and keep the partial results found so far.

- Tap a file header to fold or unfold its matches, or tap any matching line to open that file with the match selected.
- A file whose name matches shows a **File name matches** row (and **name** beside its count). A file with only a name match appears with just that row.

### Filtering files

Tap **▸ Replace and filters** below the search box to open **Files to include** and **Files to leave out**. Each field accepts glob patterns separated by commas or newlines (commas inside `{...}` braces are kept together as choices). Leave **Files to include** blank to search all allowed files.

- `*` matches any run of characters inside one name, `?` matches one character, `**` matches across any number of folders, `[abc]` and `[!abc]` match or negate character sets, and `{a,b}` matches any listed choice (for example `*.{kt,java}`). Case does not matter.
- A pattern without `/` (other than a trailing `/`) matches a file or folder name at any depth, such as `*.kt` or `tests`.
- A pattern with `/` inside or at the start is anchored to the opened folder root, such as `src/` or `/docs/*.md`.
- A trailing `/` matches folders only. Matching a folder includes or skips everything inside it.

Some files and folders are always skipped by built-in rules, regardless of filters:

- Folders: `.git`, `.hg`, `.svn`, `node_modules`, `build`, `dist`, `out`, `target`, `.gradle`, `.idea`, `.next`, `.nuxt`, `__pycache__`, `.cache`, `.venv`, `venv`, `.dart_tool`, `Pods` and `DerivedData`.
- Binary files (by extension or containing zero bytes in the first 4,096 bytes); their file names can still match.
- Files larger than 1 MiB (1,048,576 bytes).
- Results stop at 100 matching lines per file and 1,000 matches total; the status line tells you when the cap is reached.

### Replacing in files

Inside **▾ Replace and filters**, type the replacement text in **Replace with** and tap **Preview replace**. In plain mode the replacement is inserted literally; in regular expression mode `$1` (or `${name}`) inserts a captured group and `\` escapes the next character (such as `\\` or `\$`).

The **`Replace "..." with "..."`** dialog previews every file before anything is written:

- If the search stopped early or hit the 1,000-match cap, a notice warns that only the listed lines will be changed.
- Each file has an **All N line(s)** tick box and one tick box per matching line, showing the old line with the match struck through and the new line with the replacement highlighted. Untick any file or line you want to leave alone.
- Files are skipped and listed with a reason if they have unsaved changes in the editor, changed on disk since the search ran, cannot be decoded and re-encoded byte for byte in their encoding, would exceed 4 MiB after replacement, or cannot encode a character in the replacement.

When you tap **Replace**, the original bytes of each file are backed up first (up to a 64 MiB total backup cap; if more is needed, the replace refuses to start). After writing each file, the app reads it back to verify its byte stamp matches what was written; if a write fails or does not match, it restores the original file immediately. Any open, unmodified tabs for changed files reload automatically.

### Undoing the last replace

Tap **Undo last replace** under **▾ Replace and filters** (or run **Undo the last replace in files** in the [command palette](./09-command-palette.md)) to revert the most recent folder replace in one step.

- The backup is stored on disk outside cloud backups, so **Undo last replace** still works after you close and reopen the app.
- After you confirm, the app checks each file's byte stamp and restores only files that still match what the replace wrote and have no unsaved edits in the editor. Files edited afterwards are left untouched and named in the summary.
