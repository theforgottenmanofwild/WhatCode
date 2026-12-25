# Using plugins

Plugins are small programs, written in JavaScript, that add to WhatCode: commands, panels and screens, buttons for the key rows, status bar items, marks in the editor, suggestions, themes, snippets, project tasks and language servers. Each plugin runs in a sandbox with limits on time and memory, and can use only what you allowed on its review screen. Nothing is installed until you have read that screen and pressed **Install**.

## Opening the Plugins screen

- In the sidebar, tap the **<** at the top of the strip of icons, then **Plugins** (under **File explorer**, **Code editor** and **Terminal**). On the file explorer's screen the strip shows these from the start.
- Open **Settings** and tap **Plugins** under **Tools**.
- Run **Settings: Plugins** from the [command palette](../02-editing/09-command-palette.md).

The screen has two tabs. **Installed** lists your plugins, with how many there are. **Explore** is the public list of plugins; see [Finding and updating plugins](./03-finding-and-updating-plugins.md). With nothing installed, **Installed** says **No plugins yet** and offers **Explore plugins**.

Each installed plugin is a card with its name, version, author, a short description and a switch. Under it you may see **Update available**, **Update waits for you** or **1 strong warning** (or **2 strong warnings** and so on). Turn the switch off and the plugin stops and cannot use any permission; turn it on and it starts again. Tap the card for the plugin's own page.

## Installing a plugin

On the **Installed** tab, **Add plugin** offers three ways:

- **From a zip file** opens Android's file picker. The zip must hold a `plugin.json` at its top.
- **From GitHub or a link** asks for the address of a GitHub repository (`github.com/owner/name`, or just `owner/name`) or of a zip file (an `https` address that ends in `.zip`). For a repository the next screen lists its versions. See [Finding and updating plugins](./03-finding-and-updating-plugins.md#installing-from-github).
- **Write your own** explains how to load a folder as a plugin. See [Writing plugins](./04-writing-plugins.md).

You can also install from the **Explore** tab, from the sidebar's **Find plugins** panel, or from the website's [Plugins page](/plugins), whose install button opens the same review in the app.

Whichever way you choose, the plugin is only downloaded and unpacked first. Then the **Review plugin** screen shows:

- Its name, version and id, where it comes from, who wrote it and what it does. A plugin that replaces an installed one says so, and warns when the new one comes from somewhere else.
- **What it asks for**: how many permissions, and how many have a strong warning, then each permission with its reason. **Required** permissions are ones the plugin cannot run without. **Optional** ones have an **Allowed** switch: switch one off and the plugin still runs, without what that permission gives it. See [Plugin permissions](./02-plugin-permissions.md).
- **What it adds**: themes, snippets, tasks and language servers the plugin declares. A task shows its command, and a language server its command line, word for word.
- **When it starts**: each event that starts the plugin's code, such as **When WhatCode starts** or **When a python file is opened**.
- **Install** (**Update** for a newer version of an installed plugin). **Cancel** throws the unpacked files away.

A plugin whose source is built on your phone shows the exact build command in a warning and has **Build and install** instead. It runs in the terminal environment, which can do whatever you can do there. If what the build makes asks for something different from what you read, the review is shown again.

## A plugin's page

Tap a plugin on the **Installed** tab. The page has these sections:

- **About**: **Readme**, **Changelog** and **Contributors**. They come from the plugin's files or its GitHub repository, with pictures and raw HTML left out, and links that open outside the app.
- **State**: the **On** switch.
- **Versions**: where the plugin came from, a newer version that waits, **Stay on this version**, **All versions**, **Check for updates now** and **Go back to** an older one. See [Finding and updating plugins](./03-finding-and-updating-plugins.md#updates).
- **Permissions**: the same list as the review, with **Strong warnings**, the **Required** ones and the **Optional** ones with their **Allowed** switches. A permission that will ask you on its first use says so.
- **Waiting for you**: tasks or language servers a plugin declares that do not work until you tap **Allow**. See [Plugin permissions](./02-plugin-permissions.md#asking-again-on-first-use).
- **Settings and data**: **Settings of this plugin** (only when the plugin has settings) and how much it has saved.
- **When it starts**: the events that start its code.
- **Now**: whether it is running, or why it was stopped, with **Start again** and **Log and errors**.
- **Limits**, and **Remove**.

### Limits

A plugin that goes over a limit is stopped. The app keeps running, and the plugin's log says which limit it hit. Each limit has a list of choices and **Custom…**, and **Return to the default limits** puts them all back:

| Limit | What it counts | Default | Range |
| --- | --- | --- | --- |
| **Time for one step** | How long one entry of the plugin may run (starting up, one message, one timer) | 2000 ms | 50 to 60000 ms |
| **Memory** | Everything the plugin's own world may hold at once | 32 MB | 4 to 256 MB |
| **Calls in a second** | How many times it may call the `whatcode` API in a second | 100 | 1 to 2000 |

**Settings > Tools > Plugins** has an **Advanced** part under the installed plugins. There you can raise the highest time, memory and call limits that a plugin's page offers (up to 600000 ms, 1024 MB and 10000 calls), and set the script stack size (512 KB by default, 128 to 1024 KB). A new stack size is used when a plugin next starts.

### Log and errors

**Log and errors** shows what the plugin wrote with `console.log` and the other log calls, and every error it hit, with the time. **Show** picks one kind of line, **Copy what is shown** copies it, and **Clear** empties it. The log is kept while WhatCode runs.

### Remove

**Remove plugin** asks first, then deletes the plugin, its older versions and everything it saved. This cannot be undone.

## Where plugins show up

What a plugin adds appears in the places the app already has:

- **Commands** are in the [command palette](../02-editing/09-command-palette.md) as **`<plugin name>: <command>`**. A plugin with settings also adds **`<plugin name>: Settings`**.
- **Panels** are icons on the sidebar's strip, under Git. **Screens** open on top of the editor when the plugin opens them.
- **Buttons** are added at the end of the second row of [keys](../02-editing/01-key-rows.md#plugin-buttons), after your own.
- **Status items** are shown in the status bar after its own text, and can be tapped.
- **Marks** are colour behind text, a mark beside a line number or a short note after a line, in the files a plugin may mark up.
- **Suggestions** are listed in the word completion list after the language server's, and **explanations** appear when you rest on a word.
- **Themes** are extra accent colors under **Settings > Appearance**. Choosing one also applies the syntax colors it brings, under any colors you chose yourself.
- **Snippets** come after your own snippets and before the built-in ones.
- **Tasks** are listed in the sidebar's **Run and terminal** panel with your project's own. See [Project tasks](../03-running-code/04-project-tasks.md#tasks-from-plugins).
- **Language servers** are listed under **Settings > Tools > Language servers**, marked **From a plugin**. See [Language servers](../02-editing/07-language-servers.md#servers-from-plugins).

### Plugins that step into an action

A plugin with the right permission can be asked before a save, a paste, cut, **Replace all**, a text tool or a command, and can cancel it or change it. When several plugins step into the same action, the Plugins screen shows **Order before actions**: they are asked one at a time in the order they were installed, so the last one has the final word. A plugin that does not answer in time (one second) is passed over. The commands that lead to Settings never go through a plugin, so you can always open the Plugins screen and switch one off.

## Settings and saved data

Every plugin has storage of its own, so it never needs to reach your files for that: up to 256 KB in at most 1,000 keys, with each value at most 64 KB. A plugin that declares settings gets a **Settings of this plugin** page, drawn by the app, with switches, numbers, lines of text and choices. Removing a plugin deletes all of this.

What plugins saved, with their settings, is part of a [settings backup](../05-the-app/04-import-and-export.md) and of [Settings sync](../05-the-app/08-settings-sync.md). The plugins themselves, what you allowed them to do and the secrets a plugin keeps are not. Secrets are encrypted on the device and stay out of backups.
