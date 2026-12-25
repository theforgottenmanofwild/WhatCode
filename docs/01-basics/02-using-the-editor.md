# Using the editor

How the editor screen is laid out, what the menu holds, and the small helpers for writing code.

## The screen

From top to bottom:

| Area | What it does |
| --- | --- |
| Top bar | The sidebar button on the left (which toggles the sidebar, or hides and shows it when docked on wide screens), then the current file name (a dot before it means unsaved changes). On the right: the [Command palette](../02-editing/09-command-palette.md) icon (**Ctrl+Shift+P**), the terminal button (only while the [terminal](./05-terminal.md) is on), **Run** (▶), and the **⋮** menu (its entries are grouped by lines, and show their hardware keyboard shortcuts). See [Files and folders](../02-editing/03-files-and-folders.md#the-sidebar). The editor is reached from the [file explorer](./03-file-explorer.md), and Back goes back to it. |
| Tab bar | Appears under the top bar once two or more files are open, with one tab for each. See [Tabs](../02-editing/06-tabs.md). |
| Editor | The text you are editing. Long lines wrap unless you turn word wrap off (see [Word wrap](#writing-code)). Line numbers can be shown on its left (see [Appearance](../05-the-app/03-appearance.md#editor-text)), and tapping a line number sets or removes a breakpoint when debugging is supported (see [Debugging](../03-running-code/05-debugging.md)). |
| Find and replace bar | Appears above the key rows when you open find. See [Find and replace](../02-editing/02-find-and-replace.md). |
| Key rows | Two rows of extra keys: modifiers, arrows, undo, redo, save, line tools and symbols. Each row scrolls sideways on its own. See [The key rows](../02-editing/01-key-rows.md). |
| Status bar | Line and column, character count, language (such as JavaScript or YAML), line ending (LF, CRLF, CR or Mixed), character encoding (tappable), Read-only state, current scope, language server status, plugin status items (added by active plugins), and `Long lines` / `Large file mode` indicators when active. It is one line: swipe it sideways to see the rest. Tap the line and column to go to a line. |

On wide screens such as tablets and unfolded foldables, **Settings > Tools > Code editor > Layout and sidebar > Keep the sidebar open on wide screens** (on by default) docks the sidebar beside the editor instead of sliding it over the text. Toggle it with the sidebar button or **Ctrl+Alt+B**.

## Command palette

Tap the command icon in the top bar or press **Ctrl+Shift+P** to open the [Command palette](../02-editing/09-command-palette.md). It searches menu entries, editor commands, sidebar panels, project tasks, remote shells and optional [Assistant](../04-online-tools/02-assistant.md) actions (**Assistant: explain the selection** and **Assistant: fix a problem**) from one list.

## The menu

Tap **⋮** at the top right to open the menu: **New**, **Open**, **Recent files**, **Open folder**, **Files**, **Find file**, **Save**, **Save as**, **Close file**, **Run**, **Change the run command**, **Preview** (for Markdown, HTML and SVG), **Compare with saved**, **Compare with HEAD** (while the terminal is on and the file is on phone storage) and **Show the change at the cursor** (when change bars are present; see [Git](./07-git.md#in-the-editor)), language server actions when a server is active (see [Language servers](../02-editing/07-language-servers.md)), debugging actions when available (see [Debugging](../03-running-code/05-debugging.md)), **Read-only** (toggles to **Turn off Read-only** when active), **Split view** (on wide screens when two or more tabs are open), **Open in large-file viewer**, **Edit keys** and **Settings**.

- The file entries are covered in [Files and folders](../02-editing/03-files-and-folders.md).
- **Edit keys** is a quick version of **Settings > Tools > Code editor > Key Editor**, and both are covered in [The key rows](../02-editing/01-key-rows.md#changing-the-keys).
- The **⋮** turns blue, and the entry reads **Settings ●**, when an update is waiting for you. See [Updating the app](../05-the-app/02-updating.md).

## Running and previewing

**Run** (▶ in the top bar) runs the open file: Markdown opens in the preview, an HTML or SVG page opens in the [web view](../03-running-code/02-web-view.md), and other files and projects run in the terminal with a command you confirm once per project. Long-press it to change the command. See [Run](../03-running-code/01-run.md).

**Preview** (**Ctrl+Shift+Y**, or in the **⋮** menu) shows the text in the editor as it is now, saved or not: Markdown as a clean document, HTML and SVG as a page. JavaScript in the preview is off unless **Settings > Tools > Code editor > Preview and web view > Run JavaScript in HTML preview** is on. For a page with its own styles, scripts and images, use **Run**, which opens the saved file in the web view.

## Writing code

**Auto-indent.** Pressing Enter starts the new line with the same leading spaces or tabs as the line above. With smart indentation on (**Settings > Tools > Code editor > Typing > Smart indentation**), Enter after an opening bracket indents one more level, and Enter between a bracket and its closing partner opens an empty indented line between them (and so does Enter between two tags, see [Closing tags](#writing-code) below). Backspace in the spaces that start a line removes back to the previous level.

**Closing brackets and quotes.** With **Settings > Tools > Code editor > Typing > Close brackets and quotes** on (the default), typing `(`, `[`, `{` or a quote also types the closing one, and typing the closing one steps over it instead of adding another. Typing a bracket or quote over selected text wraps the selection, and Backspace between an empty pair removes both. Quotes are paired only in languages that use them, so not in plain text or Markdown.

**Closing tags.** In HTML, XML and SVG files, typing the `>` that ends an opening tag also types its closing tag and leaves the cursor between the two. Nothing is added if the tag already has one, for self-closing tags, for HTML tags that have no closing tag such as `<br>` and `<img>`, or inside a script, a style or a quoted attribute value. Turn it off with **Settings > Tools > Code editor > Typing > Close tags**; it is on by default.

**Splitting a tag pair.** In the same files, pressing Enter between an opening and a closing tag, as in `<div>|</div>`, puts the cursor on an empty, indented line between them and the closing tag on the line below. It needs **Smart indentation** to be on, and has its own switch, **Settings > Tools > Code editor > Typing > Split a tag pair on Enter**, on by default.

**Renaming a tag pair.** Changing the name in an opening tag changes it in the closing tag too, and the other way round, so `<div>` and `</div>` stay a pair as you edit one of them. Undo takes back both in one step. Nothing is changed in the partner once a name has been deleted completely, in a self-closing tag, or in a tag without a partner; to replace a name, select it and type over it. Turn it off with **Settings > Tools > Code editor > Typing > Rename both tags**; it is on by default.

**Attribute quotes.** In the same files, typing `=` after an attribute name inside an opening tag adds `""` and leaves the cursor between the quotes, and typing the closing quote steps over it. Nothing is added in text, comments, scripts or styles, inside a value that is already there, or when a quote or a value already follows. It works for typing on a keyboard, like the other typing helpers; the symbol keys of the key rows insert only the character. Turn it off with **Settings > Tools > Code editor > Typing > Quote attribute values**; it is on by default.

**Tag matching.** With the cursor in a tag in HTML, XML or SVG, that tag and its partner are highlighted. Hovering a mouse or stylus over a tag does the same. Bracket matching below follows the same switch, **Settings > Tools > Code editor > Typing > Highlight matching brackets and tags**, on by default.

**Jump to matching.** The **Jump to matching** key moves the cursor to the partner of the tag it is in, or of the bracket next to it. In a tag it goes to the start of the other tag; next to a bracket it goes next to the partner on the same side. Press it again to go back, or light **SHFT** first to select from where you were to the partner. It also works as **Ctrl+M**. It is in the default keys of row 1; if you changed your keys earlier, add it from the list of built-in keys in the Key Editor. The jump works whether or not the highlight is on.

**Bracket matching.** With the cursor next to a bracket, that bracket and its partner are highlighted, so you can see where a block starts and ends. The bracket just before the cursor is used first, then the one just after it. Nothing is highlighted while text is selected.

- `( )`, `[ ]` and `{ }` are paired in every language.
- `< >` are paired only where they mean something: as the two ends of a tag in HTML, XML and SVG, and as the brackets of generics such as `List<String>` in TypeScript, Kotlin, Java, C#, C++, Rust, Swift, Dart and Scala. Comparisons and arrows such as `a < b`, `a >= b` and `->` are not brackets.
- A bracket inside text that is colored as a string, a comment or a regular expression is never highlighted and is not counted while looking for a partner. In `f("(", x)` the first `(` is paired with the last `)`.
- The partner is looked for up to 10,000 characters away (changeable, see [Editor advanced](#editor-advanced)), so a huge file or one very long line stays quick. A bracket whose partner is farther away is not highlighted. The same goes for a bracket that has no partner.

**Expand selection.** The **Expand selection** key grows the selection one step each time you press it. A step is the next bigger of these: the word, the line, the inside of the brackets around the selection, those brackets included, the inside of the tag around it, the whole element, and at last the whole file. When a language server is working on the file, its own steps, such as a whole call or a statement, are taken too (see [Expand selection](../02-editing/07-language-servers.md#expand-selection)). Brackets and tags inside one line therefore come before the line itself. Light **SHFT** first to shrink back through exactly the steps you took. Moving the cursor, selecting by hand or editing the text starts afresh. Brackets in text that is colored as a string, a comment or a regular expression do not count, tags are used in HTML, XML and SVG, and brackets and tags are looked for up to 200,000 characters away. It also works as **Ctrl+E**, with **Shift** to shrink. It is in the default keys of row 1; if you changed your keys earlier, add it from the list of built-in keys in the Key Editor.

**Wrap in tag.** In HTML, XML and SVG, the **Wrap in tag** key asks for a tag name, with attributes if you want them, such as `a href="/"`; the closing tag uses the first word. The tag goes around the selection, or around the word at the cursor, and with neither an empty pair is added with the cursor inside. When the selection covers whole lines, the tags go on lines of their own and the lines are indented one level. A tag that can hold nothing, such as `<br>` in HTML, is refused. It also works as **Ctrl+T**.

**Remove surrounding tag.** Light **SHFT** and press **Wrap in tag** (or press **Ctrl+Shift+T**) to remove the innermost tag pair around the cursor and keep its content. If the tags and the content were on lines of their own, the tag lines are removed and the content moves back to the indentation of the tags. Wrapping and removing are each undone in one step. In other files both show a message instead. The key is in the default keys of row 1; if you changed your keys earlier, add it from the list of built-in keys in the Key Editor.

**Indentation.** One level of indentation is what the file already uses: a tab, or two to four spaces. When a file shows no such pattern, such as a new, empty or unindented file, the choice in **Settings > Tools > Code editor > Typing > Indentation** is used: **Automatic**, **Tab**, or **2**, **4** or **8 spaces**. **Automatic** is the default and means four spaces, or a tab in Go and Makefiles. The choice is used by Tab and Shift+Tab, Enter after an opening bracket, a colon in Python and YAML or between two tags, the closing bracket stepping back a level, the indent keys (**]** and **[**), and Backspace in the spaces that start a line (with smart indentation on). A file that is already indented keeps its own style, whatever is chosen. **Return to default** puts it back to **Automatic**.

**Word wrap.** Long lines wrap at the right edge of the screen and continue on the next row. To keep every line on one row, turn off **Settings > Tools > Code editor > Typing > Word wrap**; the text then scrolls sideways. The setting is on by default and applies to every file at once. The line and column in the status bar count lines of the file, not rows on the screen, so they are the same in both modes. Turning it on or off keeps the cursor in view. **Return to default** on the same page turns word wrap back on. A big file or a very long line is not wrapped, whatever this says (see [Large files](../05-the-app/06-large-files.md)).

**Clipboard.** Paste always pastes plain text, so text copied from a web page or a document does not bring its fonts and colors into the editor. Copy and cut with nothing selected take the whole line, with its line break. Each has a switch under **Settings > Tools > Code editor > Typing > Clipboard**: **Paste as plain text** and **Copy and cut the whole line**. Both are on by default, and with them off the normal Android behavior is used.

**Trailing whitespace.** With **Settings > Tools > Code editor > Typing > Trim trailing whitespace on save** on, saving by hand first removes the spaces and tabs at the ends of lines. That covers **Save**, the Save key, **Ctrl+S**, **Save as** and **Save** in the question asked when you close a changed tab. Autosave never trims. Every line keeps its ending (LF, CRLF or CR), the cursor stays where it was (or moves to the new end of its line, if it was in the removed spaces), and undo brings the spaces back in one step. Markdown files are skipped, because two spaces at the end of a line there mean a line break. The setting is off by default. To see spaces and tabs, turn on [Show whitespace](../05-the-app/03-appearance.md#editor-text).

**Symbols and Tab.** Tap a symbol key in the key rows to insert that character at the cursor. If text is selected, it is replaced. The **Tab** key inserts one level of indentation (a tab, or the number of spaces the file already uses), or indents the selected lines. You can change which keys there are with **Edit keys**.

**Line endings.** The last part of the status bar shows how the lines of the file end: **LF** (Linux, macOS and Android), **CRLF** (Windows) or **CR** (very old Mac files). **Mixed** means the file uses more than one of them. A file with no line break yet shows **LF**, which is what a new line gets. Saving never converts anything: the file is written back with the line endings it has in the editor, and a file that was **Mixed** stays exactly as mixed. To change them, tap the line ending in the status bar and pick **Line endings to LF** or **Line endings to CRLF** (see [Text tools](#text-tools)). Lines you add by pressing Enter end with LF, so adding a line to a CRLF file makes it **Mixed**; the lines that were already there are left as they are, and pasted text keeps the line breaks it came with. In a very big file the ending appears a moment after the file opens.

**Status bar choices.** **Bars and chrome** can leave out the line and column, character count, language, line ending or encoding, and sets when the scope is read and the longest text that shows one.

**Status bar.** The bar at the bottom can be hidden with **Settings > Tools > Code editor > Bars and chrome > Show the status bar**. It is on by default. Ln and Col show the cursor position, starting at 1. The character count covers the whole file. The language shown is the one picked from the file name, for example **JavaScript** for `main.js` (see [Languages and highlighting](../02-editing/04-languages.md)). After it comes the line ending (see above), the character encoding (tap to reopen with another encoding or convert on save; lossy conversions prompt before saving), **Read-only** if locked, then the current scope (see below). In a big file the bar ends with **Large file mode**, and tapping the bar says what was turned off (see [Large files](../05-the-app/06-large-files.md)).

**Pinch zoom, color swatches and clickable links.** Pinch with two fingers to scale the editor font size. Turn this on or off with **Settings > Appearance > Pinch to zoom font size**, and set its limits with **Minimum zoom size** (`10 sp` default) and **Maximum zoom size** (`32 sp` default). Inline hex color literals (`#RGB`, `#RRGGBB`, `#AARRGGBB`) show a color bar underneath, and `http://` or `https://` links are underlined and open when tapped twice (configurable in **Settings > Tools > Code editor > Navigation**).

**Diff, split view and recovery.** **Compare with saved** opens a unified diff of unsaved changes against the saved file. On wide screens, **Split view** (or **Open in split view** from a tab's menu) shows a second tab side by side. Crash recovery and external file-change checks are configurable in **Settings > Tools > Code editor > Files and recovery**.

**Assistant.** When the optional [Assistant](../04-online-tools/02-assistant.md) is configured and enabled, **Assistant: explain the selection** and **Assistant: fix a problem** are available in the command palette, and problem cards offer help with errors and warnings.

## Editor advanced

**Settings > Tools > Code editor > Editor advanced** holds limits and lists that rarely need a change. A change applies when you go back to the editor. **Return to default** at the bottom puts every choice on the page back, after asking.

| Section | Choices (default) |
| --- | --- |
| Undo | **Join edits made within** (1000 ms), **Undo steps of an ordinary file** (1,000), **Undo memory** (4,000,000 characters). A big file can keep fewer steps (see [Large files](../05-the-app/06-large-files.md)). |
| Pairs closed as you type | A switch for each of `( )`, `[ ]`, `{ }`, double quotes, single quotes and backticks (all on), and **Open a bracket pair before** (`)]}>,;:`). The pair switches apply while **Close brackets and quotes** is on. |
| Indentation | **Languages that indent after a colon** (Python, YAML), **Languages indented with tabs** (Go, Go module, Makefile), **Quote search length** (5,000 characters), **Indentation search length** (200,000 characters). |
| Bracket matching | **Bracket search distance** (10,000 characters), **Match angle brackets** (on; covers tags too), **Languages with generics**. |
| Find and replace | **Find: case sensitive**, **Find: whole word** and **Find: regular expression** (off), **Longest selection Find starts with** (100 characters), **Start Find with several lines** (off), **Matches highlighted** (3,000), **Search again in a long file after** (300 ms). |
| Word suggestions | **Words read around the cursor** (100,000 characters), **Read from each other tab** (300,000), **Other tabs read** (10), **Longest word suggested** (64), **Most word suggestions** (8), **Rows without a language server** (6), **Suggestion text size** (15 sp), **Narrowest suggestion row** (150 dp), **List kept for plugins** (25%), **Characters that ask plugins** (`.`). |
| Snippets | **Abbreviation hint after** (150 ms), **No snippet right after** (`.-$@#\`). |
| Drawing and zoom | **Whitespace mark strength** (130 of 255), **Whitespace mark size** (100%), **Indent guide search** (200 rows), **Pinch zoom step** (0.25 sp). |

## Text tools

The **Txt** key (or **Ctrl+P**) lists the tools below. Tap one to run it. Each use is a single undo step, and a message says so if there is nothing to change. Each tool also has a key of its own that you can add in the Key Editor.

| Tool | What it does |
| --- | --- |
| **Sort lines, A to Z** and **Sort lines, Z to A** | Sorts the lines. Equal lines keep their order. Capitals are ignored and numbers are read by value (`item2` before `item10`) unless you turn that off. **Ctrl+R** sorts A to Z, **Ctrl+Shift+R** Z to A. |
| **Reverse lines** | Puts the lines in the opposite order. |
| **Remove duplicate lines** | Removes each line that is the same as an earlier one. Lines that differ in capitals or spaces are different, unless you choose to ignore capitals. |
| **Upper case**, **Lower case**, **Title case** | Changes the selection, or the word at the cursor when nothing is selected. **Ctrl+U** is upper case, **Ctrl+Shift+U** lower case. |
| **Swap characters** | Swaps the character before the cursor with the one after it, or the last two at the end of a line. An emoji moves as one character. **Ctrl+I**. |
| **Indent with tabs** and **Indent with spaces** | Rewrites the spaces and tabs at the start of every line of the file, using the tab width from the settings. Whitespace inside a line, and lines with nothing else on them, are left alone. Text inside a string that spans lines counts as the start of a line too. |
| **Line endings to LF** and **Line endings to CRLF** | Changes every line break of the file, including lone CR ones. |
| **Format JSON** and **Minify JSON** | Format puts each name and each item of a list on its own line, indented. Minify takes out all the white space. They work on the selection, or on the whole file when nothing is selected. **Ctrl+Shift+J** formats. |

The line tools work on the lines you have selected when the selection touches two or more lines, and on the whole file otherwise. Every line keeps its ending, except that removing and reordering lines never adds or takes away the break at the end of the file. The two indentation tools and the two line ending tools always work on the whole file, and bookmarks stay on their lines. The JSON tools work on the selection, or on the whole file when nothing is selected. They leave the white space around the JSON alone, keep the line breaks the text already uses, copy every name, string and number exactly as it was written, and keep the names in their order. A formatted selection keeps the indentation of the line it starts on, and stays selected. The JSON must be strict: a comment, a trailing comma, single quotes or two values in a row are refused with a message that gives the line and column, and nothing is changed. Lists and objects can be nested 512 levels deep. In a text of 200,000 characters or more a tool runs on another thread, with a box that can cancel it.

**Settings > Tools > Code editor > Text tools** turns the tools off, and chooses **Ignore capitals when sorting** (on), **Sort numbers by value** (on), **Ignore capitals when comparing** for duplicates (off), the **Tab width** (1 to 16, default 4) and the **JSON indentation** (a tab, or 1 to 8 spaces, default 2). **Return to default** puts these back.

## Snippets

A snippet is a short word that stands for a piece of code. Type the word, such as `fn` or `for`, and press **Tab**: the word is replaced by the code, and the first place to fill in is selected. Type over it, then press **Tab** to go to the next place, or **Shift+Tab** to go back. After the last place, **Tab** puts the cursor where the snippet ends. **ESC**, or moving the cursor out of the snippet, stops. A place that is used twice in a snippet starts with the same text in both. The lines of a snippet take the indentation of the line it is put in, and a tab in a snippet is one level of the file's indentation. Putting a snippet in is one undo step.

The word must end at the cursor and not run on after it, and a word right after `.`, `-`, `$`, `@`, `#` or `\` (a member, a property or a variable) is never expanded, so **Tab** indents there as usual. Words are matched with their capitals.

The **Snip** key (or **Ctrl+.**) lists the snippets of the open file's language; tap one to put it in, in place of the selection. The editor comes with snippets for JavaScript, TypeScript, Python, Kotlin, Java, Go, Rust, C, C++, C#, Swift, Ruby, shell, HTML, CSS, SCSS, Less, Markdown and SQL. Active plugins can also contribute snippets.

**Your own snippets.** **Settings > Tools > Code editor > Snippets** lists the snippets you wrote. **Add a snippet** asks for the word, a name for the list, the language (or every language) and the code. In the code, `$1`, `$2` and so on are the places **Tab** goes to, in the order of their numbers; `${1:text}` starts with `text` there; `$0` is where the cursor ends up; and `\$` is a dollar sign. Tap a snippet to change or delete it. One of yours with the same word as a built-in one takes its place. You can have up to 200 snippets, with up to 4,000 characters of code each and 100,000 in all.

**Export to a file** writes your snippets to `whatcode-snippets.json`, and **Import a file** reads such a file and adds its snippets to yours: one with the word and language of one of yours replaces it, and the app says how many were added, replaced, did not fit or could not be read before anything changes. [Import and export](../05-the-app/04-import-and-export.md) keeps your snippets too.

**Emmet abbreviations.** In HTML, XML, SVG, JSX, TSX, CSS, SCSS and Less files, **Tab** after an abbreviation writes what it stands for: `ul>li*3` is a list of three items, `div#main.box` a div with an id and a class, and `pos:a` is `position: absolute;`. A small hint above the cursor shows the result first. Turn this off with **Settings > Tools > Code editor > Snippets > Abbreviations**. [Emmet abbreviations](../02-editing/08-emmet.md) lists everything that is understood.

**Settings > Tools > Code editor > Snippets** also turns snippets off, turns off the **Built-in snippets**, and turns off **Expand with Tab**, so that only the Snip key puts one in and **Tab** always indents. **Return to default** puts these three switches and **Abbreviations** back, and keeps your snippets.

## Word completion

While you type, a short list under the cursor offers the words that start with the letters you have typed. They come from the file you are in, nearest to the cursor first, and then from your other open tabs, the most common first. **Tab** takes the chosen word (the first one at the start), the up and down keys of a hardware keyboard choose another, **Esc** closes the list, and tapping a word takes it. Taking one is a single undo step, and the word replaces what you typed, so the capitals of the suggestion are kept. Typing on, moving the cursor, scrolling or leaving the editor closes the list.

The **Cmp** key (or **Ctrl+Space**) asks for suggestions at once, after any number of letters. The key is not in the default rows; add it in the Key Editor. After the word of a snippet, or an HTML or CSS abbreviation, **Tab** still puts the snippet or the tags in; the list goes with it. A number is never completed.

Only 100,000 characters on each side of the cursor are read in the file you are in, and the first 300,000 characters of at most 10 other tabs, so suggestions come as fast in a big file as in a small one. **Settings > Tools > Code editor > Completion** turns it off, sets how many letters it waits for (1 to 8, 3 at first) and how long after the last letter (0 to 1,500 ms, 250 at first), turns the other tabs off, and lets **Enter** take the suggestion (off at first, so Enter always starts a new line). **Return to default** puts these back. How much is read, how many words are offered and how the list looks are on [Editor advanced](#editor-advanced).

## Multiple cursors

Put the cursor in a word and press **+Nx** (or **Ctrl+Shift+D**): the word is selected. Press it again and a cursor is added at the next place with the same text, going on from the end of the selection and round to the start of the file. The new one is the main cursor, and the others are drawn as thin bars (or as a coloured band, where something is selected). **+All** (or **Ctrl+Shift+L**) puts a cursor at every place at once. The two keys are not in the default rows; add them in the Key Editor. A message says so when there is no more of the text, when too much text is selected, or when there are already as many cursors as **Settings > Tools > Code editor > Multiple cursors** allows.

With several cursors, typing, **Enter** (which keeps the indentation of each line), **Tab**, backspace, forward delete, cut and paste all happen at every cursor. A paste with as many lines as there are cursors gives one line to each cursor; any other paste goes in whole at every cursor. Copy puts the selected text of every cursor, one under the other, on the clipboard. The left and right arrows (on the key row, with **CTRL** for words and **ALT** for the line ends, or on a hardware keyboard) move every cursor. Brackets and quotes are not closed by themselves while there are several cursors.

Everything you do at the cursors together is one change to the text, so one undo takes it all back; a word that the keyboard composes letter by letter is one undo step too, but each key of a hardware keyboard is a step of its own. **Esc**, a touch on the text, the up and down arrows, and anything else that changes the text (undo, redo, a text tool, switching tabs) drop the extra cursors. The cursors must be within 5,000,000 characters of each other, so that the change stays one undo step.

**Settings > Tools > Code editor > Multiple cursors** turns the feature off, chooses whether capitals and whole words matter when finding the next place (capitals do at first, whole words do not), sets the most cursors (200 at first, 2 to 1,000) and turns off splitting a paste by lines. **Return to default** puts these back.

## Navigation

**Go to symbol.** The **Fn** key (or **Ctrl+O**) lists the functions, classes and headings of the open file. Type in the box to keep the names that hold your letters, then tap one to put the cursor at its name. Each row shows a mark (**ƒ** for a function, **◆** for a class or a CSS rule, **§** for a heading), the name, and its line number. Names are indented to show what holds what. The list is found line by line with a pattern for each language, not by reading the program, so a rare form (an arrow function kept in a variable, say) can be missing. Markdown and HTML list their headings, CSS its rules, YAML its top keys and INI its sections. At most 5,000 names are listed, and a text of 200,000 characters or more is read on another thread, with a box that can stop it. A plain text file shows a message. The key is in the default keys of row 1; if you changed your keys earlier, add it from the list of built-in keys in the Key Editor.

**Bookmarks.** The **Bookmark** key (or **Ctrl+B**) marks the line the cursor is on, and pressing it again on that line takes the mark away. A bar at the left edge of the editor, in the accent color, shows a marked line, with or without line numbers. The **Next bookmark** and **Previous bookmark** keys (or **Ctrl+N** and **Ctrl+Shift+N**) go to the next and the previous marked line, and round to the other end of the file after the last or the first. A mark stays with its line when lines are added or removed above it. Each tab has its own bookmarks, which are kept while the tab is open and are gone when it is closed or the app is closed. Turn them off with **Settings > Tools > Code editor > Navigation > Bookmarks**.

**Back and forward.** Go to line, Go to symbol, the bookmark keys and each search hit remember where the cursor was. The **<-** key (or **Ctrl+-**) goes back to that place, and **->** (or **Ctrl+Shift+-**) goes forward again, as in a web browser. A jump after going back drops the places you could have gone forward to. Stepping through the hits of one search counts as a single jump. The last 100 places are kept for each tab. Turn this off with **Settings > Tools > Code editor > Navigation > Back and forward**.

**Current scope.** The status bar names what holds the cursor, such as `Foo › run` for a function in a class, or the Markdown heading above it. It is found from the indentation of the lines, a quarter of a second after the last change. A language server that gives an outline names it instead, and a tap on it lists the path (see [Breadcrumbs](../02-editing/07-language-servers.md#breadcrumbs)). It is not shown in a plain text file, in a text of over 200,000 characters or in large file mode. Turn it off in **Settings > Tools > Code editor > Bars and chrome > Show the current scope**.

**Code folding.** Blocks inside `{ }`, `[ ]`, `( )` or indented blocks can be folded so only their first line stays visible, with a `…` mark at the end of the line. Tap the `▾` or `▸` arrow next to the line numbers (or tap `…`) to fold or unfold a block, use the **Fld** key to toggle the block at the cursor (**Ctrl+Shift+[** folds, **Ctrl+Shift+]** unfolds), or press **Ctrl+9** and **Ctrl+0** (**Fld-** and **Fld+**) to fold and unfold every block. Folded blocks stay with their tab until it is closed. Moving the cursor with arrow keys steps over folded blocks, and searching, Go to line, Go to symbol and Back/Forward open any fold that hides where they jump. A language server that can say which blocks fold adds its own to these (see [Folding blocks](../02-editing/07-language-servers.md#folding-blocks)). Folding is turned off in a file with very long lines or over 200,000 characters. Change **Code folding**, **Gutter markers**, **Find blocks by** (**Brackets and indentation**, **Indentation**, or **Brackets**) and **Minimum hidden lines** (1 to 20, default 1) under **Settings > Tools > Code editor > Navigation**.

## Hardware keyboard

With a physical keyboard connected, the two rows of extra keys are hidden, because the keyboard has those keys itself. They come back when it is removed. To keep them showing, turn off **Settings > Tools > Code editor > Bars and chrome > Hide the extra keys with a hardware keyboard**. To never show them, turn off **Settings > Tools > Code editor > Bars and chrome > Show the extra keys**; they come back when you turn it on again. The Ctrl shortcuts listed in [The key rows](../02-editing/01-key-rows.md#shortcuts) work on a hardware keyboard, and **Settings > Tools > Code editor > Typing** lists them too. That includes **Ctrl+Shift+P** for the command palette and **Ctrl+Shift+Y** for preview.

Hardware keyboards also support **F5** (run; **Shift+F5** stops debugging), **F6**–**F11** for debugging (**F6** start, **F8** continue, **F9** toggle breakpoint, **F10** step over, **F11** step into, **Shift+F11** step out), **Alt+1**..**9** to switch tabs (**Alt+9** goes to the last tab), and **Ctrl+Alt** shortcuts such as **Ctrl+Alt+B** (sidebar), **Ctrl+Alt+E** (Files), **Ctrl+Alt+F** (Search), **Ctrl+Alt+R** (Replace in files), **Ctrl+Alt+G** (Git), **Ctrl+Alt+N** (New), **Ctrl+Alt+O** (Open) and **Ctrl+Alt+S** (Save as). See [Keyboard shortcuts](../07-reference/01-keyboard-shortcuts.md) for the full list.

If you would rather leave Ctrl and a letter to Android, turn off **Settings > Tools > Code editor > Typing > Keyboard shortcuts**; the on-screen **CTRL** key keeps working. For screen reader and touch-target support, see [Accessibility](../07-reference/03-accessibility.md).

## Backing up your settings

**Settings > Import and export** saves your settings as a zip file, or as text on the clipboard, and reads them back. See [Import and export](../05-the-app/04-import-and-export.md) and [Settings sync](../05-the-app/08-settings-sync.md).

## Appearance

The theme, accent color, font, font size, spacing, line numbers and whitespace marks are changed in **Settings > Appearance** (see [Appearance](../05-the-app/03-appearance.md)).
