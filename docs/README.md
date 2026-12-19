# Documentation

These pages are shown on the website (`site/`) and read fine here on GitHub.

## How it is organised

```
docs/
  01-basics/
    01-getting-started.md
    02-using-the-editor.md
    ...
  02-editing/
    01-key-rows.md
    ...
  03-running-code/
    01-run.md
    ...
  04-online-tools/
    ...
  05-the-app/
    ...
  06-plugins/
    01-using-plugins.md
    ...
  07-reference/
    01-keyboard-shortcuts.md
    ...
```

The sections are:

| Section | What it holds |
| --- | --- |
| **Basics** | Installing, the editor screen, the file explorer, APK files, the terminal, the files inside Termux, Git and files on servers. |
| **Editing** | The key rows, find and replace, files and folders, languages, autosave, tabs, language servers, Emmet and the command palette. |
| **Running code** | Run, the web view, project tools, project tasks (`whatcode.tasks.json`), debugging, installing languages and what to do when a run fails. |
| **Online tools** | Pull requests and CI checks for GitHub and GitLab, and the optional Assistant. |
| **The app** | Release channels, updating, appearance, import and export, settings sync, file explorer settings, large files, the processes the app runs and sharing diagnostics. |
| **Plugins** | Using plugins and their review screen, plugin permissions, finding and updating plugins, writing plugins, the `plugin.json` file and the plugin API. |
| **Reference** | Keyboard shortcuts, accessibility, permissions and privacy, and troubleshooting, for looking things up. |

- **A folder is a section** in the website's menu. Its name gives the section title (`02-editing` becomes "Editing"), and the number sets the order of sections.
- **A file is a page.** The first `# Heading` is its title, and the number in its name sets the order within the section.
- **The page address comes from the file name without its number**: `01-key-rows.md` is `/docs/key-rows` on the website. Names must be unique across all sections, so a page can move between sections without breaking its link.
- The first paragraph under the title is used as the page's summary on the documentation index, so start each page with a plain sentence.
- Link to another page with its file path, for example `[The key rows](../02-editing/01-key-rows.md)`, or `...01-key-rows.md#changing-the-keys` for a heading. Headings get an address from their text (`## Changing the keys` is `#changing-the-keys`).
- Only `##` and `###` headings appear in the "On this page" list.
- Adding a page or a section needs no code change: add the file and the menu, index, search and previous/next links pick it up.
