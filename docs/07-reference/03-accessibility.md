# Accessibility

WhatCode sizes touch targets to at least 48dp, supports screen readers across the editor, gutter and terminal, and adapts its layout for wider screens and hardware keyboards.

## Touch targets

Clickable controls across screens, dialogs and word completion suggestion lists are kept at least 48dp tall and wide so buttons, rows and menu items remain easy to tap.

## Screen readers in the editor

While editing a file, screen readers announce the current line number, whether that line has a breakpoint and whether a debugger is stopped there.

Because drawn gutter indicators cannot receive separate focus, the editor exposes custom accessibility actions on the text box:

- **Set or remove a breakpoint on this line** (when the file can be debugged)
- **Set or remove a bookmark on this line**
- **Fold or unfold this block**

## Tabs and sidebar

- **Tab labels** announce `"<name>, tab N of M"`, and add `", unsaved changes"` when the file has been modified.
- **Tab close buttons** announce `"Close <name>"`.
- **Slide-over sidebar**: when the sidebar slides over the editor on narrow screens, the editor behind it is hidden from screen-reader focus so navigation stays inside the open drawer.

## Terminal

Screen readers read the visible terminal rows cleanly (skipping trailing blank rows), or announce `"Terminal, empty"` when nothing has been printed yet.

## Wide screens and hardware keyboards

- **Adaptive layout**: the sidebar docks beside the editor on wide screens (840 dp and wider by default), side-by-side split view opens on medium and wider screens (600 dp and wider by default) and settings and release pages keep a readable column width (760 dp and wider).
- **Hardware keyboard navigation**: open the [Command palette](../02-editing/09-command-palette.md) with **Ctrl+Shift+P** to reach editor, sidebar, file, task, remote and settings actions without touching the screen, or use the [Keyboard shortcuts](./01-keyboard-shortcuts.md).
