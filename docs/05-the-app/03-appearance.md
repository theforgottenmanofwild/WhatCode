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

## Your own themes

Tap **Your themes** under **Accent color** to add themes of your own, up to 50. A theme can set the accent, the colors of the screens and the colors of the code, separately for the light and the dark theme. Everything is optional, but a theme needs at least one color. Your themes are listed with the accents, marked **Added by you**.

- **New theme** opens the visual editor. Give the theme a name, choose **Light** or **Dark**, tap a color to change it and watch the picture at the top. **Default** goes back to the app's color. Nothing is saved until **Save theme**, and leaving with unsaved changes asks first. **Edit as JSON** shows the same theme as text.
- **Add from JSON** takes text you type or paste, and **Import a file** reads a theme file. A theme with the same `id` as one of yours replaces it, after asking.
- Tap a theme to **Use this theme**, **Edit**, **Duplicate**, **Export to a file** or **Delete** it. **Export all to a file** writes every theme.

Your themes are included in [Import and export](./04-import-and-export.md) and [Settings sync](./08-settings-sync.md). **Return to default** keeps them.

### Theme JSON

```json
{
  "themes": [
    {
      "id": "ocean",
      "name": "Ocean",
      "accent": { "light": "#176EB5", "dark": "#65B2F7" },
      "colors": {
        "light": { "background": "#EEF6FA", "editor": "#F8FCFF" },
        "dark": { "background": "#0B1722", "editor": "#08121C", "text": "#D6E4F0" }
      },
      "syntax": { "keyword": "#569CD6", "string": "#CE9178" }
    }
  ]
}
```

A single theme or a list without `"themes"` is read too. Colors are written `#RRGGBB`. `id` is up to 40 letters, digits and `. _ -`, and `name` up to 40 characters.

- `accent` is one color, or `light` and `dark`.
- `colors` is always split into `light` and `dark`. The names are `background`, `surface`, `raised`, `rail`, `editor`, `code`, `key`, `keyPressed`, `outline`, `text`, `muted` and `status`.
- `syntax` is one set for both, or `light` and `dark`. The names are `keyword`, `control`, `type`, `function`, `constant`, `property`, `string`, `number`, `comment`, `regex` and `selector`.

### What to edit to change what

Find the thing you want to change, and edit the name beside it. Anything you leave out keeps the app's own color, so an exported file lists only the colors that were set. To add another, write its name in the right place.

To change the dark theme, edit the value under `dark`; for the light theme, the one under `light`.

#### Screens (`colors`)

| What you see | Name to edit |
| --- | --- |
| The area where you type code | `editor` |
| Top bar, tab bar, key rows bar, find bar, panels and cards | `surface` |
| Background behind pages and settings, and the open tab | `background` |
| Buttons and keys | `key` |
| The highlighted row in the command palette | `keyPressed` |
| The icon strip of the sidebar, and parts of the Git diff | `rail` |
| Completion list and other pop-ups over the code | `raised` |
| Blocks of code in pop-ups, diffs and notes | `code` |
| Borders, dividers and indent guides | `outline` |
| Normal text | `text` |
| Hints, descriptions and line numbers | `muted` |
| The status bar at the bottom | `status` (its text is always white) |

#### Accent (`accent`)

`accent` is the highlight color: main buttons, switches, links, the mark on the open tab, bookmarks, and the tints of the selection and the current line.

#### Code (`syntax`)

| What you see | Name to edit | Example |
| --- | --- | --- |
| Keywords | `keyword` | `fun`, `class` |
| Words that steer the flow | `control` | `if`, `return`, `for` |
| Type names | `type` | `String` |
| Function names | `function` | `println` |
| Constants | `constant` | `MAX_SIZE` |
| Properties and keys | `property` | `name` |
| Text in quotes | `string` | `"Hello"` |
| Numbers | `number` | `42` |
| Comments | `comment` | `// a note` |
| Regular expressions | `regex` | `/ab+c/g` |
| CSS selectors | `selector` | `.button` |

Which words count as which depends on the language of the file.

#### An example

To give only the dark theme a navy editor with yellow strings, add this theme and leave everything else out:

```json
{
  "id": "navy",
  "name": "Navy",
  "colors": { "dark": { "editor": "#0B1630" } },
  "syntax": { "dark": { "string": "#FFD866" } }
}
```

To try it, open **Your themes > Add from JSON**, paste it, then tap the theme and choose **Use this theme**. You see it while the app is in dark mode. To change it later, tap the theme, choose **Edit**, then **Edit as JSON**. Changes made there are kept only after **Save theme**.

Themes stay readable: backgrounds of the light theme are kept light and those of the dark theme dark, and text, the accent, the status bar and code colors are moved to the nearest readable shade. A dark background that a theme sets takes the place of **True black** for that surface.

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

**Return to default** at the bottom of the page puts everything back: System mode, Blue, normal dark grey (**True black** off), the default font, size and spacing, pinch to zoom on with its usual limits, line numbers, whitespace marks, indent guides and the ruler off, syntax highlighting on and every syntax color. It asks you to confirm first. The same button on the **Syntax colors** page only resets the colors. Your themes, your files and your other settings are not touched.

Your Appearance choices and syntax colors are included in [Import and export](./04-import-and-export.md) and [Settings sync](./08-settings-sync.md).
