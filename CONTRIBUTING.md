# Contributing to WhatCode

WhatCode is not accepting outside contributions. Pull requests are closed automatically, and only the owner can push
to this repository.

You are welcome to ask a question or talk an idea through on the
[Discord server](https://discord.gg/bJxwDj492x).

The rest of this page is a map of the project, for the maintainer.

## Where things are

The app's code lives in `app/src/main/kotlin/com/whatcode/`, one folder per area. The full list is in the
[README](README.md#structure). The short version:

| You want to change...                          | Look in      |
| ---------------------------------------------- | ------------ |
| typing, brackets, indentation, highlighting    | `editor/`    |
| the extra keys above the keyboard              | `keys/`      |
| the file explorer and sidebar                  | `explorer/`  |
| search in files, Find file                     | `search/`    |
| opening, saving and reopening files            | `files/`     |
| a Settings screen or a saved setting           | `settings/`  |
| updates, the About page, release notes display | `update/`    |
| colors, light and dark mode, icons             | `ui/`        |
| the main editor screen, tabs, saving           | `MainActivity.kt` |
| a help page                                    | `docs/` (see `docs/README.md`) |
| the website                                    | `site/`      |

A new file goes in the folder of the area it belongs to, with the matching `package` line
(`package com.whatcode.editor` for a file in `editor/`). A new screen must also be listed in
`app/src/main/AndroidManifest.xml`, using its folder, for example `.settings.TabsActivity`.

## Build and test

Needs JDK 17 or newer and the Android SDK (platform 35).

```sh
./gradlew assembleDebug   # builds app/build/outputs/apk/debug/app-debug.apk
./gradlew test            # runs the unit tests in app/src/test
```

Rules that can be tested without a device (typing, highlighting) belong in plain Kotlin classes with a test next to
them, as `TypingLogic` and `Highlighter` do.
