# Contributing to WhatCode

WhatCode is not accepting outside contributions. Pull requests are closed automatically, and only the owner can push
to this repository.

You are welcome to ask a question or talk an idea through on the
[Discord server](https://discord.gg/bJxwDj492x).

The rest of this page is a map of the project, for the maintainer.

## Where things are

The app's code lives in `app/src/main/kotlin/com/whatcode/`, one folder per area. The full list is in the
[README](README.md#structure). The short version:

| You want to change...                              | Look in            |
| -------------------------------------------------- | ------------------ |
| screen reader labels, touch targets, modal focus   | `accessibility/`   |
| wide-screen docked sidebar, hardware shortcuts     | `adaptive/`        |
| APK inspector, archives, hex viewer                | `apk/`             |
| optional AI assistant                              | `assistant/`       |
| keeping terminal, previews and jobs alive          | `background/`      |
| streaming large-file viewer and editor             | `bigfile/`         |
| DAP debugging, breakpoints, step bar, variables    | `debug/`           |
| Share diagnostics report and redaction             | `diagnostics/`     |
| typing, brackets, indentation, highlighting        | `editor/`          |
| the file explorer and sidebar                      | `explorer/`        |
| opening, saving and reopening files                | `files/`           |
| Git client, diffs, conflicts, commit graph         | `git/`             |
| GitHub and GitLab pull/merge requests and CI       | `hosting/`         |
| the extra keys above the keyboard                  | `keys/`            |
| language servers, problems, hierarchy, hints       | `lsp/`             |
| the command palette                                | `palette/`         |
| running process registry and controls              | `processes/`       |
| FTP, FTPS, SFTP, SSH shell and remote LSP          | `remote/`          |
| Run, static page server, web view and console      | `run/`             |
| search and replace in files, Find file             | `search/`          |
| a Settings screen, backup or settings sync         | `settings/`        |
| project tasks (`whatcode.tasks.json`)              | `tasks/`           |
| terminal emulator, Alpine setup, Termux bridge     | `terminal/`        |
| Termux files screen and Trash                      | `termuxfiles/`     |
| colors, light and dark mode, icons                 | `ui/`              |
| updates, the About page, release notes display     | `update/`          |
| plugins: manifest, permissions, installing, API    | `plugins/`         |
| the crash report screen                            | `CrashReport.kt`, `CrashActivity.kt` |
| the main editor screen, tabs, saving               | `MainActivity.kt`  |
| the local Go terminal, file, git and job server    | `terminal-server/` |
| the plugin script engine (QuickJS and its bridge)  | `js-engine/`       |
| plugin API types and the plugin template           | `plugin-sdk/`      |
| a help page                                        | `docs/` (see `docs/README.md`) |
| the website                                        | `site/`            |

A new file goes in the folder of the area it belongs to, with the matching `package` line
(`package com.whatcode.editor` for a file in `editor/`). A new screen must also be listed in
`app/src/main/AndroidManifest.xml`, using its folder, for example `.settings.TabsActivity`.

## Build and test

Needs JDK 17 or newer and the Android SDK (platform 35).

```sh
./gradlew assembleDebug   # builds app/build/outputs/apk/debug/app-debug.apk
./gradlew test            # runs the unit tests in app/src/test
```

If you change the plugin API (a permission, an event, a hook, an icon or an error name), change
`plugin-sdk/whatcode.d.ts` in the same commit: a unit test fails when they differ. A new permission or a new call
also needs its page in `docs/06-plugins/` (the table in `02-plugin-permissions.md` and `06-plugin-api.md`). After
changing `js-engine/`, run `scripts/build-js-engine.sh` and commit the new files in `js-engine/prebuilt/`.

Rules that can be tested without a device (typing, highlighting) belong in plain Kotlin classes with a test next to
them, as `TypingLogic` and `Highlighter` do.
