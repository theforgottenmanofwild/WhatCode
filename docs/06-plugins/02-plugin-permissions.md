# Plugin permissions

A plugin can use only what its `plugin.json` asks for and you allow. The list is read before any of the plugin's code runs, so the review screen can show you everything first, and a call that no permission covers is turned away without the plugin getting any further.

## How permissions work

- **Declared first.** A permission that a plugin does not list is never allowed. An unknown permission name makes the whole plugin unreadable, so nothing slips through unseen.
- **Switched off means off.** A plugin that is off holds no permission at all.
- **A refusal is an answer, not a crash.** A call that is turned away comes back to the plugin as a result with `ok: false` and the error `permission_denied`, naming the permission. The plugin is expected to cope, for example by showing a message or doing less.

### Required and optional

The plugin's developer marks each permission as **strict** or **slack**:

- A **strict** permission is **Required**. The plugin cannot do its job without it, and you cannot switch it off short of switching the plugin off.
- A **slack** permission is **Optional**. It has an **Allowed** switch on the review screen and on the plugin's page. Switched off, the plugin goes on working without what that permission gives it. What you switched off stays off when the plugin updates, unless you turn it back on on the review screen.

### Scopes

Some permissions come in sizes, written as a scope in `plugin.json`:

- **`active` or `open`** for reading, changing, following and marking up files: `active` is the file you are editing, `open` is every open file. `open` covers `active`.
- **`project`** for files: the open project's folder.
- **Hosts** for the internet, such as `api.github.com` or `*.example.com` (a subdomain pattern), or `*` for every site.
- **Languages** for suggestions and explanations, such as `python`, or `*` for every kind of file.
- **Programs** for running commands, such as `git` or `node` (a name with no folder), or `*` for any.
- **`commit` or `push`** for Git. `push` covers `commit`.
- **`app`** for the app's settings.

A scope that is a choice and is left out gets the narrowest one (the first in the table below). Hosts, languages and programs must always be listed.

### Strong warnings

Some permissions, or some scopes of them, are marked **Strong warnings** because of what they could do. The review screen and the plugin's page show them together in a banner, each with a sentence that says what the plugin could do in plain words. A plugin card on the **Installed** tab says how many it has.

Also, when a plugin can both read your files or text and use the internet, the review warns that together it can send your code and anything in it to the sites it lists.

### Asking again on first use

A strong permission, and any permission the developer marked `"risky": true`, asks you again the first time the plugin uses it: a box titled **Allow \<plugin name\>?** shows the permission and its warning, with **Allow** and **Don't allow**. Until you allow it, the call is not made. On the plugin's page, such a permission says that it waits for its first use.

Tasks and language servers that a plugin declares in `plugin.json` are not calls, so they wait under **Waiting for you** on the plugin's page, each with an **Allow:** button, and do nothing until you tap it.

Some calls are asked about **every** time, whatever you answered before: running a command in the terminal environment shows the whole command and asks to run it, and pushing with Git asks before every push. Questions a plugin asks you (a message, a yes or no, a line of text or a list to pick from) are shown under the plugin's name, one at a time.

## All the permissions

| Permission | Scope | What it lets a plugin do | Strong warning |
| --- | --- | --- | --- |
| `editor.read` | `active` (default), `open` | Read the text of the file you are editing, or of every open file | With `open` |
| `editor.edit` | `active` (default), `open` | Change the text of the file you are editing, or of any open file; each change is one undo step | With `open` |
| `editor.events` | `active` (default), `open` | Be told when files are opened, closed, saved, renamed or changed, and when the cursor, selection or view moves | With `open` |
| `editor.intercept` | none | Stop or change a save, or an edit (paste, cut, **Replace all**, a text tool), before it happens | Always |
| `editor.navigate` | none | Open files of the open project, go to a line, and save the file you are editing | No |
| `editor.decorate` | `active` (default), `open` | Draw highlights, marks beside line numbers and short notes after lines | No |
| `editor.complete` | languages, or `*` | Make suggestions and explain names while you type or rest on a word, for the languages it lists | With `*` |
| `fs.read` | `project` | Read files and list folders of the open project | No |
| `fs.write` | `project` | Change, add and delete files of the open project | No |
| `terminal.run` | programs, or `*` | Run programs in the terminal environment, after you allow each run | Always |
| `net.fetch` | hosts, or `*` | Connect over `https` to the sites it lists | Always |
| `clipboard.read` | none | Read the text on the clipboard while WhatCode is in front | Always |
| `clipboard.write` | none | Put text on the clipboard | No |
| `git.read` | none | Read the status, branches, history and changes of the open project's repository | No |
| `git.write` | `commit` (default), `push` | Stage and commit, and with `push` also push; the repository's hooks may run | Always, stronger with `push` |
| `secrets` | none | Keep passwords and tokens of its own, encrypted on the device | No |
| `notifications.post` | none | Show notifications under the plugin's name | No |
| `ui.commands` | none | Add commands to the command palette | No |
| `ui.panels` | none | Add panels and screens drawn by the app, and show messages and questions | No |
| `ui.webview` | none | Show a page of its own in a sandboxed web view | Always |
| `ui.keys` | none | Add buttons to the row of keys above the keyboard | No |
| `ui.status` | none | Show items in the status bar | No |
| `ui.theme` | none | Add themes and syntax colors | No |
| `settings.read` | `app` or a list of sections | Read the app's settings | No |
| `settings.write` | `app` or a list of sections | Change the app's settings | Always |
| `config.snippets` | none | Add and change snippets | No |
| `config.tasks` | none | Add tasks to the Run panel, which run commands in the terminal environment | Always |
| `config.lsp` | none | Add language servers, which start programs on this device | Always |
| `app.override` | none | Stop a command of the app, or run another in its place | Always |

### What the strong ones can do

- **`terminal.run`** can do whatever you can do in the terminal environment: read, change and delete your files and use the internet. A list of programs does not limit that, because programs such as `sh`, `node` and `python` run whatever they are given. You see the full command before every run and can refuse it.
- **`net.fetch`** can send things from this device to the sites it lists and read what comes back. Redirects are checked too, and headers are dropped when one leads to another site.
- **`clipboard.read`** can read whatever you last copied, in any app, which may be a password or a private message.
- **`git.write`** can commit under your name. With `push` it can publish your code to a remote, which cannot be taken back from here. A push is never forced, and no login of yours is handed over.
- **`ui.webview`** runs web content. The page can load only its own files and has no network, but a web view cannot be guaranteed to stop every way of reaching the internet.
- **`settings.write`**, **`config.tasks`** and **`config.lsp`** can lead to programs starting on your phone, or to your code going somewhere else.
- **`editor.intercept`** and **`app.override`** can stand in front of your own actions.

### Settings sections

`settings.read` and `settings.write` take a list of sections, such as `"scope": ["appearance", "autosave"]`, so that a plugin reaches only those. `"app"`, or no scope, means every section. The review screen names the sections, and an update that asks for more waits for you to accept it.

| Section | What it holds |
| --- | --- |
| `appearance` | Appearance |
| `editor` | Typing, Tabs, Navigation, Text tools, Completion, Multiple cursors and Editor advanced |
| `tweaks` | Advanced choices |
| `autosave` | Autosave |
| `large_files` | Large files |
| `keys` | Key rows |
| `explorer_view` | File explorer view and sorting |
| `explorer` | File explorer |
| `explorer_apk` | Archives and APKs |
| `snippets` | Your snippets |
| `lsp` | Language servers |
| `remote_dev` | Language servers on a server |
| `remote` | Remote connections |
| `terminal` | Terminal |
| `updates` | Update check |
| `hosting` | GitHub and GitLab |
| `assistant` | Assistant |
| `settings_sync` | Settings sync |
| `git` | Git |

## What a plugin never gets

- A path into the app's own folders, or the data of other plugins.
- Your saved passwords, SSH keys and tokens. The app's settings that a plugin can read or change are only what a [settings backup](../05-the-app/04-import-and-export.md) holds, which leaves these out.
- Files outside the open project, links that lead outside it, Git's own folder, and folders in Termux or on a server.
- A way around a permission check: every call goes through the same gate.
