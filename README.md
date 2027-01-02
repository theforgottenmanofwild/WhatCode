<p align="center">
  <img src="assets/logo-round.png" alt="WhatCode logo" width="160">
</p>

<h1 align="center">WhatCode</h1>

<p align="center">
  <a href="https://github.com/WhatCode-Foundation/WhatCode/releases/latest"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/release.svg" alt="Latest release"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/releases"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/downloads.svg" alt="Downloads"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/stargazers"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/stars.svg" alt="Stars"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/forks"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/forks.svg" alt="Forks"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/watchers"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/watchers.svg" alt="Watchers"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/issues"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/issues.svg" alt="Open issues"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/pulls"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/pulls.svg" alt="Pull requests"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/WhatCode-Foundation/WhatCode" alt="License"></a>
  <a href="https://discord.gg/bJxwDj492x"><img src="https://img.shields.io/badge/Discord-join-5865F2?logo=discord&logoColor=white" alt="Discord"></a>
</p>

A development environment for Android: write, run and manage code on your phone. Written in Kotlin.

## Screenshots

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.jpg" alt="WhatCode screenshot 1" width="24%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.jpg" alt="WhatCode screenshot 2" width="24%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.jpg" alt="WhatCode screenshot 3" width="24%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.jpg" alt="WhatCode screenshot 4" width="24%">
</p>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.jpg" alt="WhatCode screenshot 5" width="24%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.jpg" alt="WhatCode screenshot 6" width="24%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.jpg" alt="WhatCode screenshot 7" width="24%">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.jpg" alt="WhatCode screenshot 8" width="24%">
</p>

## Features

- Code editor with highlighting for more than 70 languages, language servers and debugging
- Built-in Alpine Linux terminal (Termux is optional)
- File explorer with a tree view, archives (RAR is experimental, extraction only) and Trash
- Copy and move between the phone, Termux and your servers
- Git, with a commit graph
- Plugins written in JavaScript
- API tester, SQLite viewer and SQL schema editor
- Remote files over FTP and SFTP
- AI Agent and Assistant (both **Beta**, not production ready), with your own API key
- Keep only the [tools](docs/05-the-app/11-tools.md) you use, with a short first-time setup

## Languages

- **English** (`en`)
- **Français** (`fr`)

By default WhatCode follows your device language. You can switch languages on the first screen of Setup or anytime in **Settings > Look > Language**.

## Install

<!-- Badge by @flocke, from https://github.com/Kunzisoft/Github-badge (CC BY-SA 3.0) -->
<a href="https://github.com/WhatCode-Foundation/WhatCode/releases/latest"><img src="assets/get-it-on-github.png" alt="Get it on GitHub" height="80"></a>

Needs Android 8.0 or newer.

To try the newest changes early, get the [nightly build](https://github.com/WhatCode-Foundation/WhatCode/releases/tag/nightly-build). It is not tested by hand and may break.

## Links

- [Website](https://whatcode-foundation.github.io/WhatCode/) and [documentation](docs/README.md)
- [Plugins](https://whatcode-foundation.github.io/WhatCode/plugins) and [writing one](docs/06-plugins/04-writing-plugins.md)
- [Contributing](CONTRIBUTING.md) and [project structure](STRUCTURE.md)

## Build Your First Plugin

- [Writing plugins](docs/06-plugins/04-writing-plugins.md), with a first example
- [The plugin.json file](docs/06-plugins/05-plugin-manifest.md) and [the plugin API](docs/06-plugins/06-plugin-api.md)
- [Plugin permissions](docs/06-plugins/02-plugin-permissions.md)
- [Plugin SDK](plugin-sdk/README.md)

To list your plugin in the [plugin registry](https://github.com/WhatCode-Foundation/whatcode-plugins):

1. Put your plugin in a public GitHub repository with `plugin.json` at its root, and publish a release with the plugin's zip attached ([sharing a plugin](docs/06-plugins/04-writing-plugins.md#sharing-a-plugin)).
2. Fork the registry and add your repository's address, `https://github.com/owner/name`, on a new line at the end of the highest-numbered file in `urls/`.
3. Open a pull request. Change nothing else, or the Guard check fails ([listing rules](https://github.com/WhatCode-Foundation/whatcode-plugins/blob/HEAD/CONTRIBUTING.md)).

## Build
Needs JDK 17 or newer, the Android SDK (platform 35), an Android NDK and Go.

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # signed with a debug key unless KEYSTORE is set (see RELEASING.md)
```
Override the version with `-PversionName=1.2.3 -PversionCode=42`.
Release builds make a universal APK and one APK for each processor type. No native programs or libraries are
committed: Gradle builds the missing ones (and the terminal server again when it changes) with `scripts/build-native.sh`, which needs an Android NDK and Go (see
[CONTRIBUTING.md](CONTRIBUTING.md)). After changing `js-engine/`, run `scripts/build-js-engine.sh`. `./gradlew test`
runs the unit tests, which also check that `plugin-sdk/whatcode.d.ts` matches the plugin API.


## Star History

<a href="https://www.star-history.com/?repos=whatcode-foundation%2Fwhatcode&type=date&legend=bottom-right">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=whatcode-foundation/whatcode&type=date&theme=dark&legend=bottom-right" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=whatcode-foundation/whatcode&type=date&legend=bottom-right" />
   <img alt="Star History Chart" src="https://api.star-history.com/chart?repos=whatcode-foundation/whatcode&type=date&legend=bottom-right" />
 </picture>
</a>
