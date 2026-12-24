# Settings sync

Settings sync keeps your WhatCode settings, custom snippets and what your plugins saved in step across devices through a chosen folder or file. It stays off until you turn it on, and WhatCode never sends anything anywhere on its own.

## Turning it on

Open **Settings > Settings sync** (under **Backup**), or run **Settings: Settings sync** from the [command palette](../02-editing/09-command-palette.md).

Turn on **Keep settings in step** (off by default). If a folder or file is already chosen, turning it on runs a sync pass right away.

## Choosing a folder or file

Under **Place**, pick where the sync file lives using Android's document picker:

- **Choose a folder**: selects a folder and reads or creates `whatcode-settings.zip` inside it. A folder that only has the `whatcode-settings.json` of earlier versions is read from it. Once the zip file is written, the old file is replaced by a short note that says it moved, so a device on an earlier version sees a newer format instead of carrying on with settings that no longer change.
- **Create a file**: creates a new zip file (suggested name `whatcode-settings.zip`) wherever you choose.
- **Choose an existing file**: selects an existing settings file, such as one synced from another device.
- **Stop using this place**: disconnects the chosen folder or file and releases its permission.

Because this uses Android's document picker, it works with local folders as well as folders kept in sync between devices by another app or cloud storage provider.

**Return to default** at the bottom of the page switches settings sync off and stops using the chosen folder or file. The file itself is not changed or deleted.

## When it syncs

Once **Keep settings in step** is on and a place is chosen, sync runs:

- **When returning to the app**: looks at the file automatically when WhatCode comes to the front, at most once a minute.
- **When leaving a settings page**: writes your changes to the file if anything changed since the last pass, without re-reading the file if nothing changed on this device.
- **Manually**: tap **Sync now** under **Status** on **Settings > Settings sync** to run a pass immediately.

If only one side changed since the last sync, the other side follows automatically. When settings arrive from the file, a message lets you know; some changes take effect after restarting the app.

## Conflicts and unknown files

- **Conflicts**: if both this device and the file changed since they were last in sync (or they meet for the first time with different settings), nothing is overwritten. A toast alerts you, and **Settings > Settings sync** offers two choices under **Status**: **Use the settings of this device** (replaces the file) or **Use the settings in the file** (replaces the settings on this device). Both ask you to confirm first.
- **Non-backup or damaged files**: if the chosen file is not a valid WhatCode settings backup, it is left untouched and nothing is overwritten unless you explicitly tap **Replace the file with my settings** and confirm **Overwrite**.
- **Newer app versions**: unknown settings or sections written by a newer version of WhatCode are ignored and counted without crashing or discarding your compatible settings.

## What stays on each device

Settings sync uses the same backup format as [Import and export](./04-import-and-export.md), so it never includes your files, open tabs or last explorer folder. In addition, the following always stay on each device:

- Your **Keep settings in step** switch and chosen sync folder or file location.
- Custom **Remote language server commands** (**Settings > Tools > Remote connections > Language servers on a server**) and **Language server initialization options** (**Settings > Tools > Language servers**), so an external file cannot cause commands to run on a server or device.
- What a plugin saved, for each plugin that can run programs on this device (one with the `terminal.run` or `settings.write` permission). It is sent to the file but never taken from it, so a file that someone else can write cannot feed such a plugin.
- All secrets: saved server passwords, private SSH keys and passphrases, trusted server identities, GitHub and GitLab tokens and your Assistant API key.
