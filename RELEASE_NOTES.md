<!--
  Release notes for the next stable release. Write them by hand.

  - Add bullet points under the sections that apply, for example:
      - Added a Time Format setting (Settings > Appearance) (@name)
    Markdown works: **bold**, `code`, [links](https://example.com);
    @user, #123 and bare GitHub links become links in the app.
  - You can write a sentence or two above the first heading; it is kept as an introduction.
  - Sections you leave empty are left out of the release.
  - When the "Stable release" workflow runs, everything below becomes the GitHub release
    description, and the app shows the same text on its update screen.
  - After publishing, this file is reset to the empty template.
-->

## ✨ Newly added

- **Plugins**: small JavaScript programs that add commands, panels and screens, key row buttons, status items, marks in the editor, suggestions and explanations, themes and syntax colors, snippets, tasks and language servers. They run in a sandboxed script engine with limits on time, memory and calls, and each plugin can use only what you allowed on its review screen. See the new [Plugins](https://theforgottenmanofwild.github.io/WhatCode/docs/using-plugins) section of the docs
- **Plugins screen** with **Installed** and **Explore** tabs (sidebar, **Settings > Tools > Plugins** or the command palette): turn plugins on and off, read their readme, changelog and contributors, see their log and errors, set their limits and remove them
- **Review before install**: a screen lists every permission with its reason, strong warnings, what the plugin adds and what starts it. Optional permissions have a switch, strong ones ask again on first use, and running a command or pushing with Git asks every time
- **Install from** a public plugin list (searched from the app and the website's **Plugins** page), a GitHub repository with its releases or a build from source, a zip address, a zip file or an install link
- **Updates and versions**: a plugin updates by itself only when the new version asks for nothing more; otherwise it waits for your review. Stay on a version, or go back to an older one
- **Developer mode**: **Load as plugin** in the file explorer's row menu loads a plugin from a folder, reads it again when you save, and starts a new folder from a template
- **Plugin API** for the editor (read, change, follow, mark up, complete, step into saves and edits), project files, the internet, the terminal, the clipboard, Git, secrets, notifications, storage and settings, each under its own permission
- **`whatcode-plugin-sdk`** on npm (MIT) with TypeScript definitions of the API and a starter template
- **Plugin pages on the website** show each plugin's **Readme**, **Changelog** (or release notes), **Contributors** and **Versions** in tabs, with what it asks for and links to its releases and issues beside them. Pictures and HTML in a readme are not shown, and only web links in it work
- **Crash report**: when the app crashes, a **WhatCode stopped** screen shows the report with a **Copy report** button. A native crash or a freeze is shown the next time the app starts (Android 11 and newer)

## 🔌 Plugins

- Plugins can bring themes, snippets, tasks and language servers by declaring them in `plugin.json`; the review shows each task command and server command line word for word, and they do nothing until you tap **Allow**
- Plugins can show messages and ask yes or no, for a line of text or for a choice, under the plugin's name
- Plugins that hold the permission can step into a save, a paste, cut, **Replace all**, a text tool or a command, and cancel or change it. When several do, the **Plugins** screen shows the order they are asked in
- A plugin's settings page is drawn by the app from its manifest, and what plugins save is in settings backups and settings sync
- Plugins that hold the matching permission can open files, go to a line and save, mark up open files with highlights, gutter marks and notes, and offer completions and hover explanations
- Plugins can read and change the files of the open project and call the sites their manifest lists over `https`
- Plugins can read and write the clipboard (reading only while WhatCode is in front), read the Git history, stage and commit, keep encrypted secrets that stay out of backups, and show notifications under their own name
- **Asked every time**: running a program in the terminal environment shows the whole command with the strongest warning, and pushing with Git (never forced) asks before every push, whatever you answered before
- Plugin tasks appear in **Run and terminal**, plugin language servers under **Settings > Tools > Language servers**, and plugin themes under **Settings > Appearance**

## 🧰 Plugin SDK

- **`whatcode-plugin-sdk` 0.2.0** adds the types for the terminal, clipboard, Git, secrets and notifications calls, on top of the dialogs, project files, internet and editor calls from before. Update the package to type check plugins that use them
- The SDK now has a [changelog](https://github.com/theforgottenmanofwild/WhatCode/blob/main/plugin-sdk/CHANGELOG.md) that ships in the npm package
- The package is under the MIT license, and its package files are kept out of the app

## 🚀 Improved

- Updates download the APK that matches your phone's processor, which is smaller, and fall back to the universal APK
- The update screen waits and opens after another dialog is closed
- Plugin update checks that hit GitHub's request limit are queued and tried again by themselves
- The documentation index is laid out as a list of sections beside one aligned list of pages
- The website's **Plugins** list has an icon for each plugin, a **Strong warning** mark, tags you can tap to filter by, and cards that open as a whole

## ⚙️ Changed

- **Import and export** and **Settings sync** now use a `whatcode-settings.zip` that holds the settings and what plugins saved. Files in the old JSON form can still be read, and the clipboard still carries the settings as text. An old `whatcode-settings.json` in a sync folder is replaced by a note that points to the zip
- The documentation's **Reference** section moved after the new **Plugins** section, so its page addresses in the repository changed; the website's addresses did not

## 🧩 Bug fixes

- Fixed a crash on launch caused by the key rows reading plugin keys before they were set up

## 📚 Documentation

- New **Plugins** section: using plugins, plugin permissions, finding and updating plugins, writing plugins, the `plugin.json` file and the plugin API
- New pages and sections on the crash report, the zip backup, per-processor APKs, plugin buttons, tasks, language servers and themes, plus plugin entries in permissions and privacy and in troubleshooting
- README, CONTRIBUTING and RELEASING describe plugins, the plugin SDK, the script engine and code scanning
- **Finding and updating plugins** describes the website's plugin pages and their tabs
- The plugin API page lists the limits of `terminal.run`, and **Writing plugins** explains the SDK's versions. The SDK has a changelog (`plugin-sdk/CHANGELOG.md`)

## 🔧 Under the hood

- Plugins run in QuickJS, built into prebuilt libraries in `js-engine/prebuilt/` for every processor type
- `plugin-sdk/whatcode.d.ts` is checked against the app by a unit test, so a change to the API has to change it too
- CodeQL scans the workflows, Go, Java and Kotlin, JavaScript and TypeScript and Python; the Java and Kotlin scan builds the app by hand because the automatic build failed
- The site build copies each plugin's readme, changelog and contributors into `details/<id>.json` next to the plugin list, with the same limits as the app (a readme is cut at 100 KB). The workflow gives that step its `GITHUB_TOKEN`, which raises GitHub's request limit and is sent to `api.github.com` only
- Release builds make a universal APK and one for each processor type, each with a checksum file
