# Writing plugins

A plugin is a folder of files with a `plugin.json` that says what it is and what it needs, and a JavaScript file that does the work. You can write one on your phone, load it straight from its folder and see each change as you save, and later share it from a GitHub repository.

## What is in a plugin

- **`plugin.json`**, the manifest: the plugin's id, name and version, when it starts, the commands it adds, the permissions it asks for, and the themes, snippets, tasks, language servers and settings it declares. See [The plugin.json file](./05-plugin-manifest.md).
- **The main script**, named by `main` in the manifest (a `.js` or `.mjs` file). It runs in a bare JavaScript context: only the language itself, a global **`whatcode`** with the API, **`console`** (whose lines go to the plugin's log) and the timers `setTimeout`, `setInterval`, `clearTimeout`, `clearInterval` and `queueMicrotask`. There is no DOM, no Node and no `fetch`; the only way out is `whatcode`, and each call is checked against the manifest's permissions.
- Optional files: `README.md` and `CHANGELOG.md` (shown on the plugin's page), `.html` pages for screens, and any other files the plugin needs. A plugin may hold up to 500 files, 4 MB each and 8 MB together.

The API is described in [The plugin API](./06-plugin-api.md).

## Starting a plugin

1. In the **file explorer**, open the menu of a folder and choose **Load as plugin**. If you removed that action, bring it back under **Settings > Tools > File explorer > Row menu**.
2. A folder with no `plugin.json` asks **Start a plugin here?** **Add the template** writes `plugin.json`, `main.js`, `jsconfig.json` and `whatcode.d.ts` (the TypeScript definitions that an editor reads) into it. Nothing that is already in the folder is changed or written over; if a file of that name exists, nothing is written at all.
3. The **Review plugin** screen opens, as for any install. Press **Install**.

The template adds a command, follows saves in the editor, keeps a count in its own storage, shows it in a panel and has one setting. Open its `main.js` and change it.

### Developer mode

A plugin loaded from a folder is in developer mode. Its card says **from a folder**, and its page says which folder it reads.

- When you **save a file in that folder** in the editor, the plugin is read again. A new version that asks for nothing more than you approved is put in place at once, and the plugin restarts.
- A new version that asks for **more** waits for your review on the plugin's page, while the version you approved goes on running. The plugin's log says so.
- A folder that cannot be read leaves the plugin as it was, and the log says why.
- The id must stay the same. A folder that now holds another id is not loaded; load it as a new plugin.
- Files and folders whose name starts with a dot (such as `.git`) and `node_modules` are left out, and links to other places are not followed.
- A reload never runs a build; the folder's own files are loaded.
- On the plugin's page, **Read the folder again now** does it by hand and **Stop reading the folder** keeps what is installed and ends the link. A newer version then has to be installed again, as from a file.

The plugin's **Log and errors** screen shows what `console.log`, `console.error` and uncaught errors wrote, and why a plugin was stopped if it went over a limit (see [Limits](./01-using-plugins.md#limits)).

## A first plugin

`plugin.json`:

```json
{
  "id": "com.example.hello",
  "name": "Hello",
  "version": "0.1.0",
  "api": 1,
  "main": "main.js",
  "description": "Says hello to the file you are editing.",
  "activation": ["onCommand:hello.say"],
  "commands": [{ "id": "hello.say", "title": "Say hello" }],
  "permissions": [
    { "name": "ui.commands", "mode": "strict", "reason": "Adds the command Say hello" },
    { "name": "editor.read", "scope": "active", "mode": "slack", "reason": "Says the name of the file you are editing" }
  ]
}
```

`main.js`:

```js
whatcode.commands.register("hello.say", async () => {
  const file = await whatcode.editor.getActiveFile();
  if (file.ok) {
    await whatcode.ui.toast("Hello from " + file.value.name);
  } else if (file.error.code === "permission_denied") {
    await whatcode.ui.toast("Hello! (reading the open file is switched off)");
  }
});
```

`ui.toast` needs the `ui.panels` permission, so a real plugin would list it too; a call that is not allowed does not throw, it answers `{ ok: false, error }`, and this plugin would simply show nothing. That is the main rule of the API: **every call gives a promise that resolves to `{ ok: true, value }` or `{ ok: false, error: { code, message } }`, and never rejects**. Check `ok`. Because slack permissions can be switched off, a good plugin keeps working without them.

The command is listed in the manifest and the plugin starts when it is run, because of `onCommand:hello.say`. See [The plugin.json file](./05-plugin-manifest.md#when-a-plugin-starts).

## Writing on a computer

The same files are in the [whatcode-plugin-sdk](https://www.npmjs.com/package/whatcode-plugin-sdk) package on npm (MIT license):

```sh
npm install --save-dev whatcode-plugin-sdk
```

Add this line at the top of the script to get completion and type checking in an editor:

```js
/// <reference types="whatcode-plugin-sdk" />
```

Plugins run without a DOM or Node, so set `"lib": ["ES2020"]` in `jsconfig.json` or `tsconfig.json`. The starter files are in `node_modules/whatcode-plugin-sdk/template/`. The definitions describe API version 1, the version in `"api"` of the manifest.

The package has its own version, which grows when the definitions get new calls. Version 0.2.0 added the terminal, clipboard, Git, secrets and notifications calls, 0.3.0 added `UiTree`, `UiTreeNode` and more icon names, 0.4.0 added `SettingsSection`, and 0.5.0 added `Theme`, `ThemeFile` and the color names of themes, so a plugin that uses them needs that version or a newer one to be type checked. The [changelog](https://github.com/theforgottenmanofwild/WhatCode/tree/main/plugin-sdk) in the package's folder on GitHub lists what each release added.

## Sharing a plugin

- **A zip file** with `plugin.json` at its top can be installed from **Add plugin > From a zip file**, or from an address that ends in `.zip`.
- **A GitHub repository** with `plugin.json` at its root is installed with **From GitHub or a link**. Each release is a version: attach the plugin's zip to the release, or use `"source": { "kind": "build", "build": "..." }` to have the app build it from the repository's source on the person's phone. Put a `README.md` and a `CHANGELOG.md` in the repository to have them shown on the plugin's page.
- **The public list** is the [whatcode-plugins](https://github.com/theforgottenmanofwild/whatcode-plugins) repository. A plugin listed there can be found from the app and from the website's [Plugins page](/plugins).

Keep `version` in step with the release, as `1.2.0` or `1.2.0-beta.1`: the app compares versions to decide what is newer. A new version that asks for more permissions than the last waits for each person's review, so ask for as little as the plugin needs.
