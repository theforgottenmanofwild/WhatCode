# The plugin.json file

`plugin.json` is the manifest at the top of every plugin. It says what the plugin is, when it starts and everything it can use, and it is read before any of the plugin's code runs, so the [review screen](./01-using-plugins.md#installing-a-plugin) can show all of it first.

A manifest comes from outside the app, so nothing in it is trusted: sizes are capped, names are checked and a mistake makes the whole plugin unreadable, with a message that says what to fix. Keys the app does not know are ignored, so a later version can add to the format. The file may be at most 64 KB.

## A whole manifest

```json
{
  "id": "com.example.todo-lens",
  "name": "Todo Lens",
  "version": "1.2.0",
  "api": 1,
  "main": "main.js",
  "description": "Lists the TODO comments of the open files.",
  "author": "Your name",
  "tags": ["todo", "notes"],
  "activation": ["onCommand:todo.list", "onLanguage:python"],
  "commands": [{ "id": "todo.list", "title": "List the TODOs" }],
  "permissions": [
    { "name": "ui.commands", "mode": "strict", "reason": "Adds the command List the TODOs" },
    { "name": "editor.read", "scope": "open", "mode": "strict", "reason": "Finds TODO comments" }
  ],
  "settings": [
    { "key": "limit", "type": "number", "title": "Most items", "min": 1, "max": 500, "default": 50 }
  ],
  "autoUpdate": true,
  "source": { "kind": "release" }
}
```

## The fields

| Field | Required | Meaning |
| --- | --- | --- |
| `id` | Yes | Lower case words joined by dots, such as `com.example.todo-lens`, at most 80 characters. It is also the name of the plugin's folder and names it in backups, so it never changes. |
| `name` | Yes | The name shown to people, up to 60 characters. |
| `version` | Yes | `1.2.0` or `1.2.0-beta.1`. The app compares versions to decide what is newer. |
| `api` | Yes | The version of the API the plugin was written for. This version of WhatCode speaks `1`; a plugin that needs a higher one is not read, and says to update WhatCode. |
| `main` | Yes | The script that runs, a `.js` or `.mjs` file inside the plugin. |
| `activation` | Yes | When the plugin starts. A list of 1 to 50 entries. See [When a plugin starts](#when-a-plugin-starts). |
| `description` | No | What it does, up to 500 characters. |
| `author` | No | Up to 80 characters. |
| `tags` | No | Up to 10 words that help the search find it. |
| `commands` | No | The commands it adds to the command palette (up to 100). Needs `ui.commands`. |
| `permissions` | No | Everything it asks for (up to 40). See [Permissions](#permissions). |
| `contributes` | No | Themes, snippets, tasks and language servers, as data. See [What a plugin can declare](#what-a-plugin-can-declare). |
| `settings` | No | Settings the app draws a page for. See [Settings](#settings). |
| `autoUpdate` | No | `true` (the default) lets a version that asks for nothing more install by itself. `false` makes every update wait for you. |
| `source` | No | `{ "kind": "release" }` (the default) takes the plugin from a release's zip file. `{ "kind": "build", "build": "<command>" }` builds it from the repository on the person's phone. |

Text that people read (names, titles, reasons) cannot hold a line break or a control character.

## When a plugin starts

A plugin's code does not run until one of its `activation` entries happens. A plugin that matches none is never loaded.

| Entry | Starts the plugin when |
| --- | --- |
| `onStartup` | WhatCode starts. |
| `onCommand:<id>` | The command is chosen. The command must be in `commands`. |
| `onLanguage:<name>` | A file of that language comes on screen, such as `onLanguage:python`. |
| `onFilePattern:<glob>` | A file whose path matches the pattern comes on screen, such as `onFilePattern:**/*.test.js`. |
| `onEvent:<name>` | The editor event happens. Needs the `editor.events` permission. |

The names for `onEvent` are `file.opened`, `file.closed`, `file.activated`, `file.saved`, `file.renamed`, `text.changed`, `cursor.moved`, `selection.changed`, `view.scrolled`, `editor.focused`, `editor.blurred`, `folds.changed`, `bookmarks.changed` and `breakpoints.changed`.

Start as late as you can. A plugin that starts only when it is needed costs nothing the rest of the time, and the review shows each entry to the person as a sentence such as **When a python file is opened**.

## Permissions

Each entry of `permissions` is an object:

| Key | Meaning |
| --- | --- |
| `name` | One of the names in [Plugin permissions](./02-plugin-permissions.md#all-the-permissions). An unknown name makes the manifest unreadable. |
| `mode` | `"strict"` for a permission the plugin cannot work without, `"slack"` for one it can do without. Required. |
| `reason` | A sentence for the review screen that says why, up to 200 characters. Required. |
| `scope` | For permissions that come in sizes: `"active"` or `"open"`, `"project"`, a list of up to 20 hosts, languages or programs, `"commit"` or `"push"`, or `"app"`. See [Scopes](./02-plugin-permissions.md#scopes). |
| `risky` | `true` asks the person again on first use, as a strong permission always does. |

A permission may be listed once. A plugin that lists `commands` must have `ui.commands`, and one that lists `contributes` of a kind needs that kind's permission.

Ask for as little as the plugin needs, and mark a permission `"slack"` whenever the plugin can carry on without it: slack permissions have a switch, a plugin that asks for less is quicker to trust, and a new version that asks for more has to wait for each person's review.

## What a plugin can declare

`contributes` holds things the plugin adds as plain data. They work without the plugin's code running, and the review shows them word for word.

| Key | Needs | What it adds |
| --- | --- | --- |
| `themes` | `ui.theme` | Up to 50 themes |
| `snippets` | `config.snippets` | Up to 200 snippets |
| `tasks` | `config.tasks` | Tasks for the Run panel |
| `servers` | `config.lsp` | Up to 10 language servers |

### Themes

```json
"themes": [
  {
    "id": "ocean",
    "name": "Ocean",
    "accent": { "light": "#176EB5", "dark": "#65B2F7" },
    "syntax": { "keyword": "#569CD6", "string": "#CE9178" }
  }
]
```

- `accent` is one color, used in both themes, or an object with `light` and `dark`.
- `syntax` holds colors by kind of code: `keyword`, `control`, `type`, `function`, `constant`, `property`, `string`, `number`, `comment`, `regex` and `selector`. Give one set for both themes, or `{ "light": {...}, "dark": {...} }`.
- `colors` sets the colors of the screens, always as `{ "light": {...}, "dark": {...} }`. The names and the readability rules are those of [your own themes](../05-the-app/03-appearance.md#theme-json). Versions of the app without screen colors ignore them, and refuse a theme that has nothing else.
- Colors are written `#RRGGBB`. A theme needs at least one color.
- A theme is listed under **Settings > Appearance** with the accents. See [Appearance](../05-the-app/03-appearance.md).

### Snippets

```json
"snippets": [
  { "prefix": "tl", "name": "Todo line", "body": "// TODO: $1", "lang": "Python" }
]
```

`prefix` is the word that expands, `name` is shown in the list (the prefix when left out), `body` is the text with `$1` stops, and `lang` limits the snippet to a language. They go through the same checks as the snippets you write yourself under **Settings > Tools > Code editor > Snippets**.

### Tasks

Tasks have the same fields as in [Project tasks](../03-running-code/04-project-tasks.md#task-fields): `name`, `command`, `cwd`, `run` and `matcher`. They appear in the **Run and terminal** panel (see [Tasks from plugins](../03-running-code/04-project-tasks.md#tasks-from-plugins)) and do nothing until the person taps **Allow**.

### Language servers

```json
"servers": [
  {
    "id": "py",
    "name": "My Python server",
    "languages": ["Python"],
    "rootMarkers": ["pyproject.toml"],
    "command": ["my-ls", "--stdio"],
    "description": "A language server for Python",
    "looseFiles": true
  }
]
```

- `command` starts the server speaking the language server protocol over its standard input and output. Its first word is the name of a program with no folder in it.
- `languages` are the languages it serves, `rootMarkers` the file names that tell where a project starts, and `looseFiles` lets it work on a file that is not in a project.
- A server is listed under **Settings > Tools > Language servers**, marked **From a plugin**. See [Servers from plugins](../02-editing/07-language-servers.md#servers-from-plugins).

## Settings

`settings` declares what a person can change. The app draws a **Settings of this plugin** page from it, checks every value against it, and puts the values in [backups](../05-the-app/04-import-and-export.md). The plugin reads them with `whatcode.config`.

| `type` | Holds | Other keys |
| --- | --- | --- |
| `boolean` | A switch | `default` (`false` when left out) |
| `number` | A whole number | `min`, `max` (within a billion either way), `default` |
| `text` | One line | `maxLength` (1 to 500, 200 when left out), `default` |
| `choice` | One of a list | `options`, each a string or `{ "value", "label" }`, and `default` |

Every setting has a `key` (a short name that starts with a letter) and a `title`, and may have a `description`. A plugin may declare up to 50 settings. A `default` must be a value the setting can hold.

## Checking a manifest

- **Load as plugin** (see [Writing plugins](./04-writing-plugins.md#starting-a-plugin)) says **This folder was not loaded** with the reason when the manifest cannot be used, and in developer mode a manifest that breaks after a save leaves the plugin as it was and says why in its log. The TypeScript definitions in the [whatcode-plugin-sdk](https://www.npmjs.com/package/whatcode-plugin-sdk) package list the permission names.
- The template that **Load as plugin** writes has a manifest with a command, a panel, a setting and two slack permissions, which makes a good starting point.
