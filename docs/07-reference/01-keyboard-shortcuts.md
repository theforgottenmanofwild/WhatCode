# Keyboard shortcuts

Every shortcut of WhatCode on one page, grouped by what you want to do. The editor shortcuts work with the on-screen **CTRL** key and with a hardware keyboard; the details of each are in [The key rows](../02-editing/01-key-rows.md#shortcuts). Hardware keyboard shortcuts can be turned off in **Settings > Tools > Code editor > Typing > Keyboard shortcuts**, and shortcut hints also appear right beside commands in the [Command palette](../02-editing/09-command-palette.md).

On the on-screen keys, **CTRL** and **SHFT** apply to the next key: tap once to use one for a single key, twice to lock it on, a third time to turn it off. A letter that is not a shortcut shows a message instead of typing.

## Command palette and navigation

| Shortcut | Action |
| --- | --- |
| **Ctrl+Shift+P** | Open the Command palette |
| **Ctrl+Alt+B** | Show or hide the sidebar |
| **Ctrl+Alt+E** | Open the Files sidebar |
| **Ctrl+Alt+F** | Search in files |
| **Ctrl+Alt+R** | Replace in files |
| **Ctrl+Alt+G** | Open the Git panel |
| **Ctrl+Alt+N** | New file |
| **Ctrl+Alt+O** | Open |
| **Ctrl+Alt+S** | Save as |
| **Alt+1** to **Alt+8** | Switch to tab 1–8 |
| **Alt+9** | Switch to the last tab |

**Alt+1** to **Alt+9** work when the editor is showing and the terminal does not have focus. See [Command palette](../02-editing/09-command-palette.md) and [Tabs](../02-editing/06-tabs.md).

## Files and tabs

| Shortcut | Action |
| --- | --- |
| **Ctrl+S** | Save |
| **Ctrl+W** | Close the tab |
| **Ctrl+Tab** | Next tab |
| **Ctrl+Shift+Tab** | Previous tab |

See [Tabs](../02-editing/06-tabs.md) and [Autosave](../02-editing/05-autosave.md).

## Editing text

| Shortcut | Action |
| --- | --- |
| **Ctrl+Z** / **Ctrl+Y** | Undo / redo (**Ctrl+Shift+Z** also redoes) |
| **Ctrl+A**, **Ctrl+C**, **Ctrl+X**, **Ctrl+V** | Select all, copy, cut, paste. Paste is always plain text. With nothing selected, copy and cut take the whole line |
| **Ctrl+D** | Copy the line down |
| **Ctrl+K** | Delete the line |
| **Ctrl+L** | Select the line, with its line break |
| **Ctrl+J** | Join the line with the next one |
| **Ctrl+Enter** | Open a new line below and move to it (**Ctrl+Shift+Enter** opens it above) |
| **Ctrl+]** / **Ctrl+[** | Indent / outdent the line or selected lines |
| **Ctrl+/** | Comment or uncomment the line or selected lines |
| **Tab** / **Shift+Tab** | Indent / remove one level of indent; after a snippet word or an Emmet abbreviation, put the code in |
| **Ctrl+U** / **Ctrl+Shift+U** | Upper case / lower case |
| **Ctrl+R** / **Ctrl+Shift+R** | Sort lines A to Z / Z to A |
| **Ctrl+I** | Swap the two characters round the cursor |
| **Ctrl+Shift+J** | Format JSON |

## Finding and moving around

| Shortcut | Action |
| --- | --- |
| **Ctrl+F** or **Ctrl+H** | Find and replace |
| **Ctrl+G** | Go to line |
| **Ctrl+O** | Go to symbol |
| **Ctrl+B** | Add or remove a bookmark |
| **Ctrl+N** / **Ctrl+Shift+N** | Next / previous bookmark |
| **Ctrl+-** / **Ctrl+Shift+-** | Back to / forward from where the cursor jumped |
| **Ctrl+M** | Jump to the matching tag or bracket |
| **Ctrl+E** / **Ctrl+Shift+E** | Expand / shrink the selection |
| **Ctrl+9** / **Ctrl+0** | Fold all blocks / unfold all blocks |

With the arrow keys: **Ctrl** jumps by word (left and right) or to the start and end of the file (up and down), **Alt** jumps to the start and end of the line, and **Shift** selects.

## Tools and helpers

| Shortcut | Action |
| --- | --- |
| **Ctrl+P** | Text tools |
| **Ctrl+Shift+Y** | Preview Markdown, HTML or SVG |
| **Ctrl+.** | Snippets |
| **Ctrl+Space** | Suggest words |
| **Ctrl+T** / **Ctrl+Shift+T** | Wrap in a tag / remove the tag pair around the cursor |
| **Ctrl+Shift+D** | Add a cursor at the next place with the same text |
| **Ctrl+Shift+L** | Put a cursor at every place with the same text |
| **Ctrl+Shift+G** | Show or hide the indent guides |
| **Ctrl+Q** | Show or hide the column ruler |
| **Esc** | Stop filling in a snippet, close the word completion popup, close the find bar, or clear the selection |

Blocks fold with **Ctrl+{** (or **Ctrl+Shift+[**) and unfold with **Ctrl+}** (or **Ctrl+Shift+]**); see [Code folding](../01-basics/02-using-the-editor.md#navigation). See [Using the editor](../01-basics/02-using-the-editor.md) for what each tool does.

## Run and debugging

| Shortcut | Action |
| --- | --- |
| **F5** | Run |
| **F6** | Debug this file |
| **Shift+F5** | Stop debugging |
| **F8** | Continue debugging |
| **F9** | Toggle breakpoint on this line |
| **F10** | Step over |
| **F11** | Step into |
| **Shift+F11** | Step out of this function |

These F-keys apply when the editor is showing and do not steal keys when the terminal has focus. The **Run** key is not in the default rows; add it in the Key Editor to run from the key rows. See [Run](../03-running-code/01-run.md#the-run-key) and [Debugging](../03-running-code/05-debugging.md).

## Make your own

Keys you use often can be put where you want them. **Settings > Tools > Code editor > Key Editor** reorders, removes and adds keys, and each language can have its own symbols. See [Changing the keys](../02-editing/01-key-rows.md#changing-the-keys).

## Terminal

**Ctrl+\`** shows or hides the terminal quick panel in the editor.

In the terminal, a row of keys holds **Esc**, **Tab**, **Ctrl**, **Alt**, the arrows and a few more. **Ctrl** and **Alt** apply to the next key; tap twice to keep them on, a third time to release. A hardware keyboard sends its own Ctrl, Alt, function and arrow keys to the program. See [Terminal](../01-basics/05-terminal.md#using-it).
