# Getting started

WhatCode is a small dev tool app for Android, with a file explorer and a code editor. The [file explorer](./03-file-explorer.md) browses and manages the files on your phone. The editor opens and saves plain-text and source files, highlights common languages, and puts the symbols and shortcuts that are hard to use on a phone keyboard in two scrollable rows above it. With the optional [terminal](./05-terminal.md), **Run** (▶) runs your code and projects, and opens web pages and dev servers in an in-app [web view](../03-running-code/02-web-view.md).

## Requirements

- Android 8.0 (API 26) or newer
- About 5 MB of free storage for the app itself, plus extra space if you download the built-in Alpine Linux terminal, language servers or debuggers

The editor opens the files you pick in Android's picker, or open with the app, and the files you open in the [file explorer](./03-file-explorer.md). To show the folders on your phone's storage, the file explorer needs **All files access**. The app asks for it only the first time you open a folder that needs it, never when it starts, and the explorer still shows what it can reach if you say no. The app also asks for two permissions that only the updater uses: **Internet**, to look for and download new builds from GitHub, and **Install unknown apps**, to install a downloaded update. See [Updating the app](../05-the-app/02-updating.md). On Android 13 and newer, turning on background session keeping asks for **Notifications** so the foreground service can stay visible. If you switch the optional [terminal](./05-terminal.md) from the built-in Alpine Linux environment to Termux, it adds one more permission, **Run commands in Termux environment**, asked for only when you set up Termux. See [Permissions and privacy](../07-reference/02-permissions-and-privacy.md).

## Install

1. Download the APK from the [download page](/download). Choose **Stable** unless you want the latest changes.
2. Open the downloaded file from your browser's downloads or your Files app.
3. If Android asks, allow your browser or Files app to **install unknown apps**.
4. Tap **Install**, then **Open**.

Builds are not published on Google Play, so Android shows an "unknown source" prompt the first time. The APK is signed; you can compare its SHA-256 checksum with the one on the download page before installing.

## Update

The app checks GitHub for a newer build of its own channel every time it opens, and asks before it downloads anything. You can also open **Settings** (in the file explorer's menu, or the editor's **⋮** menu at the top right), then **Update App**, and tap **Check now** at any time. See [Updating the app](../05-the-app/02-updating.md).

You can still update by hand: download the newer APK from the [download page](/download) and install it over the old one. Your files are untouched. The app keeps only a few settings, the list of files that were open (see [Tabs](../02-editing/06-tabs.md)) and, while an update is waiting to be installed, the downloaded APK.

Stable and nightly builds share one app ID and one signing key, so either can update the other. Android only installs an update with a higher build number, so a stable build you downloaded last week will not replace a nightly built yesterday. See [Release channels](../05-the-app/01-release-channels.md).

## Help and community

Ask questions, share ideas or just chat on the [Discord server](https://discord.gg/bJxwDj492x). Bugs and feature requests can also go in the Forums on the website.

## Next

**Basics**

- [Using the editor](./02-using-the-editor.md)
- [File explorer](./03-file-explorer.md)
- [APK files](./04-apk-files.md)
- [Terminal](./05-terminal.md)
- [Termux files](./06-termux-files.md)
- [Git](./07-git.md)
- [Remote files](./08-remote-files.md)

**Editing**

- [The key rows](../02-editing/01-key-rows.md)
- [Find and replace](../02-editing/02-find-and-replace.md)
- [Files and folders](../02-editing/03-files-and-folders.md)
- [Languages and highlighting](../02-editing/04-languages.md)
- [Autosave](../02-editing/05-autosave.md)
- [Tabs](../02-editing/06-tabs.md)
- [Language servers](../02-editing/07-language-servers.md)
- [Emmet abbreviations](../02-editing/08-emmet.md)
- [Command palette](../02-editing/09-command-palette.md)

**Running code**

- [Run](../03-running-code/01-run.md)
- [The web view](../03-running-code/02-web-view.md)
- [Project tools](../03-running-code/03-project-tools.md)
- [Project tasks](../03-running-code/04-project-tasks.md)
- [Debugging](../03-running-code/05-debugging.md)
- [Installing languages](../03-running-code/06-installing-languages.md)
- [Run troubleshooting](../03-running-code/07-run-troubleshooting.md)

**Online tools**

- [Pull requests and CI](../04-online-tools/01-pull-requests-and-ci.md)
- [Assistant](../04-online-tools/02-assistant.md)

**The app**

- [Release channels](../05-the-app/01-release-channels.md)
- [Updating the app](../05-the-app/02-updating.md)
- [Appearance](../05-the-app/03-appearance.md)
- [Import and export](../05-the-app/04-import-and-export.md)
- [File explorer settings](../05-the-app/05-file-explorer-settings.md)
- [Large files](../05-the-app/06-large-files.md)
- [Processes](../05-the-app/07-processes.md)
- [Settings sync](../05-the-app/08-settings-sync.md)
- [Diagnostics](../05-the-app/09-diagnostics.md)

**Plugins**

- [Using plugins](../06-plugins/01-using-plugins.md)
- [Plugin permissions](../06-plugins/02-plugin-permissions.md)
- [Finding and updating plugins](../06-plugins/03-finding-and-updating-plugins.md)
- [Writing plugins](../06-plugins/04-writing-plugins.md)
- [The plugin.json file](../06-plugins/05-plugin-manifest.md)
- [The plugin API](../06-plugins/06-plugin-api.md)

**Reference**

- [Keyboard shortcuts](../07-reference/01-keyboard-shortcuts.md)
- [Permissions and privacy](../07-reference/02-permissions-and-privacy.md)
- [Accessibility](../07-reference/03-accessibility.md)
- [Troubleshooting](../07-reference/04-troubleshooting.md)
