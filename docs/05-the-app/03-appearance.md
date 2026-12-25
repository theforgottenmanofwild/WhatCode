# Appearance

Appearance changes how the app and the editor look: the theme, the accent color, the editor font, the spacing and the colors of the code. Every choice is saved at once and used on every screen.

## Opening it

Open **Settings** (from the file explorer's menu, or **⋮ > Settings** in the editor) and tap **Appearance** under **Look**. To find a page without going through the groups, type part of its name or of what is on it in **Search settings** at the top of the screen. Matching pages are listed first, then single settings with the page each is on; tap one to open that page. A picture of the editor at the top shows each choice as you make it.

A row that another choice has turned off is dimmed. Tap it to see why, such as which setting to turn on first. This works the same on the other settings pages.

## Light, Dark or System

- **Light** uses bright surfaces with strong contrast.
- **Dark** uses low-glare colors for dim rooms.
- **System** follows your device's light or dark setting, and the app changes with it. This is the default.

**True black** under **Dark style** swaps the dark grey backgrounds of the dark theme for black. It saves battery on OLED screens and has no effect in the light theme, where it is dimmed.

## Accent color

Pick **Blue**, **Teal**, **Green**, **Orange**, **Purple** or **Pink**. The accent is used for buttons, switches, links, the cursor, the selection and the status bar. Every accent has a light and a dark shade, so text on it stays easy to read in both themes. Blue is the default.

A [plugin](../06-plugins/01-using-plugins.md) that holds the `ui.theme` permission can add themes of its own, up to 50 each. They are listed by name under the built-in accents, with the plugin they come from, in a list that scrolls. Choosing one also applies the syntax colors it brings, under any colors you chose yourself in **Syntax colors**. A plugin's accent is moved to the nearest shade that passes the same readability checks as the built-in ones, so a plugin cannot make text unreadable. Its themes are listed only while the plugin is on.

## Editor text

- **Editor font** is **Monospace**, **Serif monospace** or **Sans-serif**. They all come with Android. Sans-serif is easier on the eye, but the columns of a file do not line up in it.
- **Font size** goes from 10 to 28 sp. The default is 15.
- **Pinch to zoom font size** (on by default) lets a two-finger pinch on the editor change the font size, between **Minimum zoom size** and **Maximum zoom size**. The minimum can never be set above the maximum.
- **Line height** goes from 100% to 200% in steps of 10. The default is 100%.
- **Margins** are **Compact**, **Normal** or **Comfortable**, and set how much room there is round the text.
- **Highlight the current line** gives the line with the cursor a soft background. It is off by default.
- **Show line numbers** adds a column on the left that numbers the lines of the file. It is off by default. With word wrap on, a line that takes several rows is numbered on its first row only. The number of the line with the cursor is bold and in the text color, and the column grows with the number of the last line. The numbers use the editor font and size, and stay in place when the text scrolls sideways.
- **Show whitespace** draws a faint dot for each space and a faint arrow for each tab, in the theme's muted color. Only the text on screen is marked, and the file itself is not changed. It is off by default.
- **Indent guides** draws a faint line at each level of indentation, so you can see which block a line is in. A level is what the file uses (two to four spaces, or a tab), and an empty line inside a block keeps the block's lines. It is off by default. Guides are not drawn in a file with a very long line (see [Large files](./06-large-files.md#very-long-lines)). The **Ind** key and **Ctrl+Shift+G** show or hide them.
- **Column ruler** draws a line down the editor after the number of characters set in **Ruler column** (20 to 200, default 80). It is placed by the width of a 0, so with the **Sans-serif** font it is only approximate. It is off by default. The **Rul** key and **Ctrl+Q** show or hide it (see [Keyboard shortcuts](../07-reference/01-keyboard-shortcuts.md)).
- **Syntax highlighting** under **Syntax colors** colors keywords, strings, comments and the rest by the language of the file. It is on by default. With it off the text keeps one color; your syntax colors are kept for when you turn it on again.

## Syntax colors

Tap **Syntax colors** to choose your own color for keywords, control words, types, functions, constants, properties, strings, numbers, comments, regular expressions and CSS selectors. Choose **Light** or **Dark** at the top first: the two themes keep their own colors.

Tap a row to open its color editor. Move the **Red**, **Green** and **Blue** sliders, or type a code such as `#C586C0`, and the sample shows the result on the real editor background. Tap **Use this color** to keep it, **Default** to go back to the original color, or **Cancel**.

A color that would be hard to read on the editor background is shown in the nearest shade that is easy to read, and the editor tells you which one. This also keeps your colors readable if you turn on true black later.

## Return to default

**Return to default** at the bottom of the page puts everything back: System mode, Blue, normal dark grey (**True black** off), the default font, size and spacing, pinch to zoom on with its usual limits, line numbers, whitespace marks, indent guides and the ruler off, syntax highlighting on and every syntax color. It asks you to confirm first. The same button on the **Syntax colors** page only resets the colors. Your files and your other settings are not touched.

Your Appearance choices and syntax colors are included in [Import and export](./04-import-and-export.md) and [Settings sync](./08-settings-sync.md).
