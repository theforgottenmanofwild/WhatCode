# The plugin API

A plugin's script reaches the app through one global object, **`whatcode`**. This page lists what is on it. The exact types are in `whatcode.d.ts`, which comes with the [whatcode-plugin-sdk](https://www.npmjs.com/package/whatcode-plugin-sdk) package and with the template (see [Writing plugins](./04-writing-plugins.md#writing-on-a-computer)); a test keeps that file in step with the app, so it is always right for this version.

## Results

Every call returns a promise that **never rejects**. It resolves to one of:

```js
{ ok: true, value }
{ ok: false, error: { code, message, permission } }
```

Always check `ok`. The error `code` is one of:

| Code | Meaning |
| --- | --- |
| `permission_denied` | The permission is not declared, is switched off, was not approved on first use, or its scope is too narrow. `permission` names it. |
| `invalid_argument` | An argument is missing or of the wrong kind. |
| `not_declared` | The thing is not in `plugin.json` (a command, for example). |
| `unavailable` | What was asked for is not there right now, such as an open file. |
| `stale` | The file changed since the `version` you named. |
| `read_only` | The file is open read-only. |
| `quota_exceeded` | The plugin's storage is full. |
| `unknown_method` | The app has no call of that name. |
| `internal` | The app failed while doing it. |

`whatcode.permissions.has(name)` tells, without a call, whether a permission is in force: declared, the plugin is on, and for a slack permission its switch is on. `whatcode.plugin` holds the plugin's `id`, `name` and `version`, and `whatcode.api` is `1`.

## What is there besides `whatcode`

`console` (its lines go to the plugin's [log](./01-using-plugins.md#log-and-errors)), `whatcode.log` (`debug`, `info`, `warn` and `error`), `setTimeout`, `setInterval`, `clearTimeout`, `clearInterval` and `queueMicrotask`. There is no DOM, no Node and no `fetch`.

A plugin that goes over a [limit](./01-using-plugins.md#limits) is stopped, so keep each step short and do long work in pieces.

## Commands

`whatcode.commands.register(id, handler)` gives the app the function to run when the command is chosen. The command must be in `commands` of the manifest, and the plugin needs `ui.commands`.

## The editor

Offsets count UTF-16 units, as positions in a JavaScript string do. Lines and columns count from 1. Calls that take `options` can name a `file` (the id of an open file; a file other than the one being edited needs the scope `open`) and a `version` (the call is refused with `stale` if the text has changed since).

| Call | Needs | What it does |
| --- | --- | --- |
| `editor.getActiveFile()` | `editor.read` | The file being edited: its id, version, name, path, language, `modified`, `length` and `text` (`text` is `null` if the file has more than 2,000,000 characters) |
| `editor.getOpenFiles()` | `editor.read`, scope `open` | Every open file |
| `editor.getText(options)` | `editor.read` | The text of one file (returns `unavailable` if it has more than 2,000,000 characters) |
| `editor.getSelection(options)` | `editor.read` | The selection, with its line and column |
| `editor.setSelection(start, end, options)` | `editor.edit` | Selects a range |
| `editor.edit(edits, options)` | `editor.edit` | Makes the edits, each `{ start, end, text }`, as one undo step |
| `editor.replaceSelection(text, options)` | `editor.edit` | Replaces the selected text |
| `editor.open(path, { line, column })` | `editor.navigate` | Shows a file of the open project |
| `editor.goToLine(line, column)` | `editor.navigate` | Moves the cursor |
| `editor.save()` | `editor.navigate` | Saves the file being edited, as your own save does |
| `editor.decorate(key, marks, options)` | `editor.decorate` | Draws marks under a key of your own; the same key again replaces them |
| `editor.undecorate(key, options)` | `editor.decorate` | Takes the marks away |
| `editor.on(name, listener)` | `editor.events` | Calls the listener each time the event happens |
| `editor.off(name, listener)` | `editor.events` | Stops calling it |

`marks` hold `highlights` (`{ start, end, kind }`), `gutter` (`{ line, kind }`) and `notes` (`{ line, text, kind }`). A `kind` is `info`, `success`, `warning`, `error` or `accent`; the app chooses the shade.

Ask for events at the top of the script, so the event that started the plugin is not missed. The events are the ones listed under [When a plugin starts](./05-plugin-manifest.md#when-a-plugin-starts). Each carries the `file` and whether it is the one being edited; `text.changed` also says where the change started, how much went and came and who made it (`by` is the id of a plugin, or `null` for you), or `reloaded: true` when the whole file is reloaded from disk (omitting `start`, `removed`, `added` and `text`).

## Stepping into actions and answering questions

`whatcode.hooks.on(name, handler)` calls a function before an action happens or when the app asks a question, and uses what it returns. A function that returns nothing lets the action go on as it is, and one that does not answer in time is passed over. Action hooks (`file.save`, `text.edit` and `command.run`) have a 1-second (1,000 ms) deadline and may include `reason` when cancelling; question hooks (`completion.request` and `hover.request`) have an 800 ms deadline.

| Hook | Needs | What it is told | What it may return |
| --- | --- | --- | --- |
| `file.save` | `editor.intercept` | The file, and why (`manual` or `autosave`) | `{ cancel: true, reason }` or `{ edits }` |
| `text.edit` | `editor.intercept` | What is being done (`paste`, `cut`, `replaceAll` or `textTool`) and the edits it would make (`null` with multiple cursors) | `{ cancel: true, reason }` or `{ edits }` (`cut` and `edits: null` can only be cancelled, not rewritten) |
| `command.run` | `app.override` | The command | `{ cancel: true, reason }` or `{ command }` to run another instead |
| `completion.request` | `editor.complete` | The word so far, where it is and what was typed to bring the list up | `{ items: [{ label, insert, detail, kind }] }` |
| `hover.request` | `editor.complete` | The word at the place | `{ text, title }` |

Several plugins stepping into the same action are asked one at a time, in the order they were installed (see [Plugins that step into an action](./01-using-plugins.md#plugins-that-step-into-an-action)). Changing a save or an edit also needs `editor.edit`. Suggestions and explanations are questions, not actions: every answer that comes in time is used.

## Panels, screens, keys and the status bar

These need `ui.panels` (panels, screens and the messages below), `ui.keys` or `ui.status`.

- **`ui.setPanel({ id, title, icon, body })`** makes or replaces a panel on the sidebar's strip (up to 8 panels). `removePanel(id)` takes it away.
- **`ui.setScreen({ id, title, body })`** makes a screen that the app draws from `body` (up to 8 screens); `openScreen(id)` shows it and `removeScreen(id)` removes it. A screen can instead take `page`, a `.html` file inside the plugin shown in a sandboxed web view, which also needs `ui.webview`; `postToPage(id, data)` and `onPageMessage(handler)` pass messages to and from it. The page can load only its own files and has no network.
- **`ui.setKey({ id, label, icon, description, action })`** adds a button to the [key rows](../02-editing/01-key-rows.md#plugin-buttons) (up to 12 keys). It needs a `label` (up to 6 characters) or an `icon`, and a `description` that screen readers read.
- **`ui.setStatus({ id, text, tooltip, tone, action, priority })`** shows an item in the status bar (up to 8 items, `text` up to 40 characters).
- **`ui.toast(text)`**, **`ui.confirm(message, title)`**, **`ui.prompt(title, { value, hint })`** and **`ui.pick(title, items)`** show a message, ask yes or no, ask for a line of text and offer a list. They appear under the plugin's name, and one question of a plugin is open at a time. Cancelling gives `false` or `null`.
- **`ui.onAction(handler)`** is called when the person taps a button, key, status item, list item or tree entry with an `action`, changes a `switch` or `choice` that has an `action`, or presses Done in a field. The event says which `action` it was, where it came from (`panel`, `screen`, `key` or `status`), the `item` that was tapped and the `values` of every field on the screen.

A `body` is built from nodes: `column`, `row` and `card` (which hold `children`), `text` (with a `style` of `body`, `title`, `heading`, `caption` or `code`), `icon`, `button`, `input`, `switch`, `choice`, `list`, `tree`, `progress`, `divider` and `spacer`. A plain string is a text. Colors are never named: a `tone` of `default`, `muted`, `accent`, `danger` or `success` is drawn in the app's own colors, so a plugin always matches the theme. Icons are chosen from the app's own set (`IconName` in the definitions).

A `body` can have up to 400 nodes nested up to 10 levels deep, 300 list or tree items in total, 60 options in a `choice`, and 4,000 characters per `text` node.

A `tree` node has the shape `{ type: "tree", nodes: [{ id?, title, subtitle?, icon?, action?, expanded?, children? }] }` and can nest up to 8 levels deep. Every entry counts toward the 300-item and 400-node limits and needs a distinct `id` (defaulting to its positional path, such as `"0"` or `"0.1"`). `expanded` sets the initial state, and the person's own open or closed state persists across redraws. Tapping an entry with `children` and no `action` toggles it open or closed; tapping an entry with `action` calls `onAction` with `item` set to the entry's `id`, and only its arrow toggles open or closed.

```js
await whatcode.ui.setPanel({
  id: "todos",
  title: "TODOs",
  icon: "commands",
  body: {
    type: "column",
    children: [
      { type: "text", text: "3 items", style: "heading" },
      { type: "list", items: [{ id: "a", title: "Fix the parser", subtitle: "main.js:12", action: "open" }] },
      { type: "button", label: "Refresh", action: "refresh", kind: "primary" },
    ],
  },
});
whatcode.ui.onAction(async (event) => {
  if (event.action === "refresh") { /* ... */ }
});
```

## Files and the internet

| Call | Needs | What it does |
| --- | --- | --- |
| `fs.read(path)` | `fs.read` | The text of a UTF-8 file of at most 1 MB |
| `fs.list(path)` | `fs.read` | The names, kinds and sizes in a folder |
| `fs.write(path, text)` | `fs.write` | Makes or replaces a file, and the folders it needs |
| `fs.delete(path)` | `fs.write` | Deletes a file, a link or an empty folder |
| `net.fetch(url, options)` | `net.fetch` | An `https` request to a site the manifest lists; the answer has `status`, `headers`, `text` (up to 1 MB) and `url` |

Paths are relative to the open project's folder. Links that lead outside it and Git's own folder are refused, and folders in Termux or on a server cannot be reached. `net.fetch` checks every redirect and drops the headers when one leads to another site.

## The terminal, the clipboard, Git, secrets and notifications

| Call | Needs | What it does |
| --- | --- | --- |
| `terminal.run({ program, args, cwd, timeoutMs })` | `terminal.run` | Runs a listed program in the terminal environment without a shell, and answers with `exit`, `output` (up to 64 KB), `truncated` and `timedOut`. You see the whole command and must allow it every time. One command runs at a time. `timeoutMs` is from 1,000 to 600,000 and is 60,000 when left out; a command has at most 100 arguments of up to 4,000 characters each and 8,000 characters in all. |
| `clipboard.readText()` | `clipboard.read` | The text on the clipboard (or `null` when nothing is there), only while WhatCode is in front |
| `clipboard.writeText(text)` | `clipboard.write` | Puts text on the clipboard |
| `git.status()`, `git.branches()`, `git.log({ limit, path })`, `git.diff({ path, staged })` | `git.read` | Reads the repository whose top is the open project |
| `git.stage(paths)`, `git.commit(message)` | `git.write` | Stages and commits; the repository's hooks may run |
| `git.push({ remote, branch })` | `git.write` with scope `push` | Pushes, never forced, after asking you every time |
| `secrets.get`, `set`, `delete`, `keys` | `secrets` | The plugin's own secrets (up to 50 secrets, keys up to 100 characters, values up to 16,000 characters), encrypted on the device and left out of backups |
| `notifications.post({ key, title, text })`, `notifications.cancel(key)` | `notifications.post` | Shows a notification under the plugin's name, or replaces the one with the same key (at most 1 every 5 seconds and 20 per hour) |

## Storage and settings

- **`storage`** keeps any JSON value under a text key (`get`, `set`, `delete`, `keys(prefix)` and `clear`). It needs no permission and has a quota of 256 KB in at most 1,000 keys, each value up to 64 KB; going over gives `quota_exceeded`.
- **`config`** reads and sets the plugin's own [settings](./05-plugin-manifest.md#settings): `get(key)`, `all()`, `set(key, value)` and `onChange(handler)`, which is called with all the values when the person changes one. It needs no permission.
- **`settings`** reads and changes the app's own settings, by the sections a [settings backup](../05-the-app/04-import-and-export.md) has: `list()` and `get(section, key)` need `settings.read`, and `set(section, key, value)` needs `settings.write` (a value of `null` puts the setting back to its default). Saved passwords, keys and tokens are not among them. A permission with a [list of sections](02-plugin-permissions.md#settings-sections) reaches only those: `list()` returns nothing else, and `get` or `set` for another section is refused.

## Example

A plugin that marks every TODO in the file being edited:

```js
/// <reference types="whatcode-plugin-sdk" />

async function mark() {
  const file = await whatcode.editor.getActiveFile();
  if (!file.ok) return;
  const highlights = [];
  for (const m of file.value.text.matchAll(/TODO/g)) {
    highlights.push({ start: m.index, end: m.index + 4, kind: "warning" });
  }
  await whatcode.editor.decorate("todos", { highlights });
}

whatcode.editor.on("file.saved", mark);
whatcode.editor.on("file.activated", mark);
whatcode.commands.register("todo.mark", mark);
```

Its manifest would ask for `editor.decorate`, `editor.read` and `editor.events` with the scope `active`, and `ui.commands`, and start with `onEvent:file.activated` and `onCommand:todo.mark`.
