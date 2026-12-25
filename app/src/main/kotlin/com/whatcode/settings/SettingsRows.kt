package com.whatcode.settings

import android.app.Activity
import com.whatcode.bigfile.Saving
import com.whatcode.keys.KeyEditorActivity
import com.whatcode.settings.explorer.ExplorerArchivesActivity
import com.whatcode.settings.explorer.ExplorerSafetyActivity
import com.whatcode.settings.explorer.ExplorerSortActivity
import com.whatcode.settings.explorer.ExplorerStartActivity
import com.whatcode.settings.explorer.ExplorerTapsActivity
import com.whatcode.settings.explorer.ExplorerViewActivity
import com.whatcode.update.UpdateAppActivity

/**
 * The single settings on each page, for the search box of the Settings screen. A title is written as the page writes
 * it. A test holds the switches and number rows of the pages against this list, so a new one cannot be left out.
 */
object SettingsRows {
    /** [part] is the part of the Language servers page to open, for a setting that is inside one. */
    class Row(
        val page: Class<out Activity>,
        val title: String,
        val description: String,
        val part: LspActivity.Part? = null,
    )

    val all: List<Row> = buildList {
        fun on(page: Class<out Activity>, vararg rows: Pair<String, String>) {
            for ((title, description) in rows) add(Row(page, title, description))
        }
        fun lsp(part: LspActivity.Part, vararg rows: Pair<String, String>) {
            for ((title, description) in rows) add(Row(LspActivity::class.java, title, description, part))
        }

        for (tweak in Tweaks.all) {
            val page = when (tweak.group) {
                Tweaks.Group.KEYS, Tweaks.Group.STATUS -> BarsActivity::class.java
                Tweaks.Group.TABS -> TabsActivity::class.java
                Tweaks.Group.EXPLORER -> ExplorerViewActivity::class.java
                Tweaks.Group.TRASH -> ExplorerSafetyActivity::class.java
                Tweaks.Group.TERMINAL -> TerminalActivity::class.java
                Tweaks.Group.VIEWER -> LargeFileActivity::class.java
                Tweaks.Group.LSP -> LspActivity::class.java
                Tweaks.Group.TASKS, Tweaks.Group.DEBUG -> DebuggersActivity::class.java
                Tweaks.Group.LAYOUT -> LayoutActivity::class.java
                Tweaks.Group.PLUGINS -> PluginsActivity::class.java
                Tweaks.Group.UPDATES -> UpdateAppActivity::class.java
            }
            val part = if (tweak.group == Tweaks.Group.LSP) LspActivity.Part.ADVANCED else null
            add(Row(page, tweak.title, tweak.about, part))
        }
        on(
            AppearanceActivity::class.java,
            "Color mode" to "System, light or dark theme",
            "True black" to "Black backgrounds in the dark theme, for OLED screens",
            "Accent color" to "Color of buttons, switches, links and the cursor",
            "Editor font" to "Typeface of the code",
            "Size and spacing" to "Font size and line spacing",
            "Pinch to zoom font size" to "A two-finger pinch on the editor scales the text",
            "Minimum zoom size" to "Smallest size a pinch goes to",
            "Maximum zoom size" to "Largest size a pinch goes to",
            "Highlight the current line" to "Marks the line the cursor is on",
            "Show line numbers" to "A numbered column left of the text",
            "Show whitespace" to "Faint marks for spaces and tabs",
            "Indent guides" to "A faint line for each level of indentation",
            "Column ruler" to "A line down the editor after a number of characters",
            "Ruler column" to "Where the column ruler is drawn",
            "Syntax highlighting" to "Colors code by the language of the file",
        )
        on(KeyEditorActivity::class.java, "Change keys by language" to "Extra keys that suit the open file")
        on(
            TypingActivity::class.java,
            "Close brackets and quotes" to "Types the closing one for you",
            "Smart indentation" to "Indents after an opening bracket or colon",
            "Close tags" to "Types the closing HTML or XML tag",
            "Split a tag pair on Enter" to "Puts the cursor on an empty line between two tags",
            "Rename both tags" to "Changes the closing tag with the opening one",
            "Quote attribute values" to "Adds quotes after = in a tag",
            "Highlight matching brackets and tags" to "Marks the partner of the bracket or tag at the cursor",
            "Copy and cut the whole line" to "With nothing selected, takes the line",
            "Paste as plain text" to "Drops fonts and colors from pasted text",
            "Indentation" to "Tabs or a number of spaces for a new file",
            "Word wrap" to "Long lines continue on the next row",
            "Trim trailing whitespace on save" to "Removes spaces at the ends of lines",
            "Keyboard shortcuts" to "Ctrl shortcuts on a physical keyboard",
        )
        on(
            AdvancedEditorActivity::class.java,
            "Join edits made within" to "Typing run that one undo takes back",
            "Undo steps of an ordinary file" to "Length of the undo history",
            "Undo memory" to "Characters the undo history may hold",
            "Close ( )" to "Auto-close round brackets",
            "Close [ ]" to "Auto-close square brackets",
            "Close { }" to "Auto-close curly brackets",
            "Close double quotes" to "Auto-close \"",
            "Close single quotes" to "Auto-close '",
            "Close backticks" to "Auto-close `",
            "Open a bracket pair before" to "Characters a new pair may touch",
            "Languages that indent after a colon" to "Block languages",
            "Languages indented with tabs" to "Default tab languages",
            "Quote search length" to "Limit on long lines",
            "Indentation search length" to "How much of a file is read",
            "Bracket search distance" to "How far a partner is looked for",
            "Match angle brackets" to "Pairs < and >",
            "Languages with generics" to "Where < > are generics",
            "Whitespace mark strength" to "Opacity of space and tab marks",
            "Whitespace mark size" to "Dots and arrows",
            "Indent guide search" to "Rows looked at around an empty line",
            "Pinch zoom step" to "Smallest size change of a pinch",
            "Find: case sensitive" to "Kept between searches",
            "Find: whole word" to "Kept between searches",
            "Find: regular expression" to "Kept between searches",
            "Longest selection Find starts with" to "Selection put in the search box",
            "Start Find with several lines" to "Multi-line selection in Find",
            "Matches highlighted" to "Most find highlights",
            "Search again in a long file after" to "Wait after typing",
            "Words read around the cursor" to "Completion scan",
            "Read from each other tab" to "Completion scan",
            "Other tabs read" to "Completion scan",
            "Longest word suggested" to "Word completion",
            "Most word suggestions" to "Word completion",
            "Rows without a language server" to "Suggestion list height",
            "Suggestion text size" to "Popup font",
            "Narrowest suggestion row" to "Popup width",
            "List kept for plugins" to "Plugin suggestions",
            "Characters that ask plugins" to "Plugin trigger",
            "Abbreviation hint after" to "Hint delay",
            "No snippet right after" to "Characters that block Tab expansion",
        )
        on(
            TabsActivity::class.java,
            "Open files in tabs" to "A tab for each open file",
            "Reopen last files" to "Brings back the open files on start",
        )
        on(
            BarsActivity::class.java,
            "Show the extra keys" to "The rows of keys above the keyboard",
            "Hide the extra keys with a hardware keyboard" to "Hides the rows while a physical keyboard is connected",
            "Show the status bar" to "Line, column, language and line ending",
            "Show the current scope" to "The class and function around the cursor",
        )
        on(
            LayoutActivity::class.java,
            "Split view on wide screens" to "A second tab side by side",
            "Keep the sidebar open on wide screens" to "Docks the sidebar beside the editor",
            "Show bookmarks" to "In the file explorer sidebar",
            "Show recent files" to "In the file explorer sidebar",
            "Show storage volumes (SD card / USB)" to "In the file explorer sidebar",
        )
        on(
            FilesRecoveryActivity::class.java,
            "Crash recovery journal" to "Offers to restore unsaved edits after a sudden close",
            "Detect external file changes" to "Offers to reload a file that changed on disk",
        )
        on(
            WebViewSettingsActivity::class.java,
            "Run JavaScript in HTML preview" to "For HTML files you trust",
            "Remember web view console lines" to "Keeps console history for next time",
        )
        on(
            NavigationActivity::class.java,
            "Bookmarks" to "Mark lines and jump between them",
            "Back and forward" to "Returns to where the cursor was",
            "Code folding" to "Folds blocks of code out of sight",
            "Gutter markers" to "Fold arrows beside the line numbers",
            "Find blocks by" to "Brackets, indentation or both, for folding",
            "Minimum hidden lines" to "Smallest block that can be folded",
            "Hex color swatches" to "A color bar under color codes",
            "Clickable links" to "Tap a URL in the text to open it",
        )
        on(
            TextToolsActivity::class.java,
            "Text tools" to "Sorting, case, duplicates and indentation tools",
            "Ignore capitals when sorting" to "Sorting lines",
            "Sort numbers by value" to "item2 comes before item10",
            "Ignore capitals when comparing" to "Removing duplicate lines",
            "Tab width" to "Spaces one tab stands for",
            "JSON indentation" to "One level of Format JSON",
        )
        on(
            SnippetsActivity::class.java,
            "Snippets" to "Short words that turn into code",
            "Built-in snippets" to "The snippets that come with the editor",
            "Expand with Tab" to "Tab after a snippet word puts it in",
            "Abbreviations" to "Emmet-style HTML and CSS shortcuts",
        )
        on(
            CompletionActivity::class.java,
            "Suggest words" to "A list of words under the cursor while you type",
            "Letters first" to "Letters typed before words are suggested",
            "Wait after typing" to "Delay before looking for words",
            "Words of the other open tabs" to "Suggests words from other tabs",
            "Enter takes the suggestion" to "Off, Enter always starts a new line",
        )
        on(
            MultiCursorActivity::class.java,
            "Multiple cursors" to "Type in several places at once",
            "Match capitals" to "When finding the next place",
            "Whole words only" to "When finding the next place",
            "Most cursors" to "Limit on cursors at once",
            "One line to each cursor" to "How pasted lines are shared out",
        )
        on(
            AutosaveActivity::class.java,
            "Autosave" to "Saves the open file by itself",
            "Save after you stop typing for" to "Autosave delay",
            "Also save when I leave the app" to "Saves when you switch to another app",
        )
        on(
            LargeFileActivity::class.java,
            "Large file mode" to "Turns things off so a big text stays quick",
            "Large files start at" to "Characters that make a file large",
            "Very large files start at" to "Characters that make a file very large",
            *Saving.entries.map { it.label to "In large and very large files" }.toTypedArray(),
            "Undo steps kept" to "Undo history of a big text",
            "Longest line" to "Longer lines are not colored or wrapped",
            "Wait after typing" to "Delay before a long text is colored again",
            "Lines colored around the screen" to "Coloring of a long text",
            "Open in viewer above" to "Size that uses the read-only viewer",
            "When opening a file this large" to "Ask, use the viewer or use the editor",
            "Word wrap in the viewer" to "Long lines in the large-file viewer",
            "Follow the end of the file (tail)" to "Scrolls to new lines of a growing log",
            "Line index checkpoint interval" to "Seek speed of the viewer",
            "Search match cap" to "Most matches the viewer counts",
        )

        on(
            ExplorerViewActivity::class.java,
            "Layout" to "Detailed, compact or grid",
            "Row height" to "Density of the list layouts",
            "Tile size" to "Size of grid tiles",
            "Show the size" to "Under each name",
            "Show the date" to "Under each name",
            "Show how many items a folder holds" to "Under each folder name",
            "Show file extensions" to "Off shows notes.txt as notes",
            "Show file icons" to "Off shows a plain icon",
            "Dates" to "How dates are written",
            "Time" to "12 or 24 hour clock",
            "Sizes" to "1000 or 1024 bytes to a kB",
        )
        on(
            ExplorerSortActivity::class.java,
            "Sort by" to "Order of the files",
            "Direction" to "Ascending or descending",
            "Folders first" to "Off mixes folders with files",
            "Read numbers as numbers" to "file2 comes before file10",
            "Ignore capital letters" to "In the order of names",
            "Show hidden files" to "Names that start with a dot",
            "Remember sort per folder" to "Separate sorting for each folder",
        )
        on(
            ExplorerStartActivity::class.java,
            "Start in" to "Folder the explorer opens on",
            "Type a path in the path bar" to "Tap the folder name to type where to go",
            "Pull down to refresh" to "Reads the folder again",
            "Back goes up a folder" to "Back leaves the app only from the top",
        )
        on(
            ExplorerTapsActivity::class.java,
            "Show the ⋮ button on rows" to "Opens the menu of a row",
            "Pressing and holding a row" to "What a long press does",
            "Tapping a text file" to "Open in the editor, another app or ask",
            "Tapping a file that isn't text" to "Images, zips and apps",
        )
        on(
            ExplorerSafetyActivity::class.java,
            "Ask before deleting" to "Confirms delete and move to Trash",
            "Empty Trash" to "Deletes what is in the Trash for good",
            "When a name is taken" to "What a paste does with a same-named file",
        )
        on(
            ExplorerArchivesActivity::class.java,
            "Default extract folder" to "Where archives are extracted to",
            "Archive size limit" to "Most uncompressed bytes to extract",
            "Archive entry limit" to "Most files to extract",
            "Tapping an APK" to "Info, install, browse or ask",
            "Ask before installing" to "Shows package details first",
            "After installing" to "What happens once an APK is installed",
            "Warn on downgrade" to "Lower version code than the installed app",
            "Warn on different signature" to "Signing certificate differs",
            "Compute SHA-256 hash" to "In APK info",
            "Compute MD5 hash" to "In APK info",
            "Show app icon and name on APK rows" to "Reads them from each APK",
            "APK icon cache limit" to "Icons kept in memory",
            "Show Latest build shortcut in sidebar" to "Pins the newest built APK",
        )

        lsp(
            LspActivity.Part.SERVERS,
            "Offer to set up a server" to "Asks when a file has no server installed",
        )
        lsp(
            LspActivity.Part.PROBLEMS,
            "Underline" to "Which errors and warnings are underlined",
            "Words at the end of the line" to "Problem text beside the code",
            "Marks at the right edge" to "Where the problems are in the file",
            "Easy taps" to "A tap beside a short error counts",
            "Fade unused code" to "Dims what is not used",
            "Strike through deprecated names" to "Marks deprecated names",
            "State and counts in the status bar" to "Server state and problem counts",
            "Say why nothing works" to "Setup hints in the status bar",
        )
        lsp(
            LspActivity.Part.POPUP,
            "What opens it" to "Gesture that opens the tap popup",
            "Show the whole reason at once" to "Off, a long reason has a More button",
            "Lines before More" to "Length of a shortened reason",
            "Tallest popup" to "Popup height",
            "Close by itself" to "Seconds before the popup closes",
            "Buttons" to "Quick fix, definition, references and copy",
            "Offer quick fixes" to "In the popup",
            "Styled text" to "Code and headings in hover information",
            "Mouse or pen rest" to "Hover delay",
        )
        lsp(
            LspActivity.Part.SUGGEST,
            "Types and notes beside suggestions" to "Completion details",
            "Kind marks" to "Function, class, variable and so on",
            "Add imports" to "A suggestion adds its import",
            "Match letters anywhere" to "Fuzzy matching of suggestions",
            "Most suggestions" to "Limit on the list",
            "Rows in view" to "Height of the suggestion list",
            "Signature help" to "Parameters of the call you are typing",
            "Follow the parameter" to "Signature help moves with the cursor",
        )
        lsp(
            LspActivity.Part.EDITING,
            "Format on save" to "Only when you save yourself",
            "Highlight other uses" to "Of the name at the cursor",
            "Semantic colors" to "Colors names by what they are",
            "Biggest file" to "Size limit for semantic colors",
            "Inlay hints" to "Types and parameter names at the end of a line",
            "Which hints" to "Kinds of inlay hints",
            "Hide hints and lenses on the line you type on" to "Shown again when the cursor moves away",
            "Biggest file for hints" to "Size limit for inlay hints",
            "Code lens" to "References and Run test lines",
            "Which lenses" to "Kinds of code lens",
            "Biggest file for code lens" to "Size limit for code lens",
            "Symbols in the project" to "Which symbols the project search lists",
            "Most symbols listed" to "Limit of the project search",
            "Call and type hierarchy" to "Callers, calls, parents and children",
            "Deepest hierarchy level" to "Depth limit of the hierarchy",
            "Most entries under one name" to "Width limit of the hierarchy",
            "Smarter expand selection" to "Uses the server's selection steps",
            "Folding from servers" to "Blocks the server says can fold",
            "Links from servers" to "Tap paths and links the server finds",
            "Underline links" to "Shows what can be tapped",
            "Breadcrumbs from servers" to "Class and function in the status bar",
        )
        lsp(
            LspActivity.Part.RUNNING,
            "Work on files outside a project" to "Errors and suggestions for a single file",
            "Max servers running at once" to "Limit on language servers",
            "Stop idle servers after" to "Seconds before an idle server stops",
            "Start servers only when needed" to "Lazy start",
        )

        on(GitHostingActivity::class.java, "Use GitHub and GitLab" to "Pull requests, merge requests and CI")
        on(
            GitSettingsActivity::class.java,
            "Pull" to "Merge, rebase or fast forward",
            "Lines of context" to "Unchanged lines around each change in a diff",
            "Ignore whitespace" to "Leaves space changes out of diffs",
            "Layout" to "Unified or side by side diffs",
            "Change bars" to "Marks lines that differ from the last commit",
        )
        on(
            AssistantActivity::class.java,
            "Use the assistant" to "Explains code and writes commit messages",
            "Most text sent" to "Limit on what is sent to the service",
        )
        on(
            TerminalActivity::class.java,
            "Terminal" to "Turns the terminal on or off",
            "Terminal backend" to "Termux or the built-in environment",
            "Keep sessions after closing the app" to "How long sessions live",
            "Keep running in the background" to "A notification keeps sessions alive",
            "Shell" to "Shell of new tabs",
            "A new tab opens in" to "Start folder of new tabs",
            "Font size" to "Terminal text size",
            "Scrollback" to "Lines of history",
            "Cursor" to "Cursor shape",
            "Blinking cursor" to "In the terminal",
            "Colors" to "Terminal color scheme",
            "Extra-keys row" to "Keys above the keyboard in the terminal",
            "Keys in the row" to "Choose the terminal's extra keys",
            "Mouse reporting" to "Taps and scrolls reach programs",
            "Bracketed paste" to "Programs can tell pasted text from typed",
            "Haptic feedback on key presses" to "Vibration on terminal keys",
            "On the terminal bell" to "Sound, vibration or flash",
            "Default height" to "Height of the quick panel",
            "Reopen where it was" to "Quick panel state",
        )
        on(SettingsSyncActivity::class.java, "Keep settings in step" to "Sync through a folder or file")
        on(UpdateAppActivity::class.java, "Check for updates when the app opens" to "Looks for a newer build on start")
    }
}
