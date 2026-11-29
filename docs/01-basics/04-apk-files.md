# APK files

Inspect `.apk` files, compare them with what is already installed, and install or share them from the file explorer.

## Tapping an APK

Tapping a `.apk` file in the file explorer opens a sheet with **APK info**, **Install**, **Browse contents**, **Extract** and **Share** (or goes straight to info, install or browsing archive contents, depending on **Settings > Tools > File explorer > APK files**).

## APK info

**APK info** reads the package without opening or installing it:

- App name, icon and package name.
- Version name and version code.
- Minimum, target and compile SDK levels.
- Native ABIs found under `lib/`.
- File size, plus SHA-256 and MD5 checksums.
- Signing certificate SHA-256 fingerprint, subject, issuer and validity dates.
- Requested permissions (with dangerous permissions marked) and listed activities, services, receivers and providers.

## Comparing before install

When the installed package is visible to WhatCode, **APK info** and the install prompt compare it with the APK:

- Whether this file is an **Update**, the **Same** version, or a **Downgrade**.
- A warning when the signing certificate differs from the installed app (updating in place would fail) or when installing a downgrade.

On Android 11 and newer, Android hides most other installed packages unless granted visibility; in that case, Android's installer checks conflicts and downgrades when you tap **Install**.

## Installing

**Install** uses the same `PackageInstaller` flow as WhatCode's own updater:

- If **Allow installing unknown apps** is not enabled for WhatCode yet, a prompt explains why in one line and opens Android's permission screen.
- When installing fails, the message names the cause (signature mismatch, downgrade, low storage, damaged package, blocked or cancelled).
- After a successful install, the explorer can ask whether to delete the `.apk` file, delete it automatically, or always keep it (see [File explorer settings](../04-the-app/05-file-explorer-settings.md#apk-files)).

## Browsing and extracting archives

**Browse contents** opens `.apk`, `.zip`, `.jar` and `.aar` archives read-only right in the file explorer:

- Text entries open read-only in the editor with syntax highlighting.
- Compiled binary XML files (such as `AndroidManifest.xml`) are decoded automatically into readable XML using `resources.arsc` strings when present, and opened read-only in the editor.
- Binary entries (such as `classes.dex`, `.so` libraries and `resources.arsc`) open in the read-only **Hex viewer**, which also works directly on any binary file from the row menu (`Hex viewer`) or when a binary file is rejected by the large-file viewer.
- **Extract** unpacks the whole archive or any entry or folder inside it. While it works, a box shows the name of the file it is at and a progress bar with the amount unpacked. **Cancel** stops it and leaves no half-written file behind; **Hide** closes the box and lets it go on, and **Keep the screen from turning off** keeps the phone awake until it is done.
- When a file is already in the folder, an **Overwrite file?** box shows the existing file and the one in the archive, each with its size and date. Choose **Replace**, **Rename** (keeps both), **Skip** or **Cancel**. Tick **Apply to all files** to use the same answer for every other file that is already there. Nothing is asked if no name clashes.
- A path that would lead outside the folder (a `..` entry) is left out, never written, and the rest of the archive still extracts. The result message says how many were left out.
- A zip bomb is caught by how much an archive unpacks compared with its size, and extraction does not start if the disk does not have room for it. A project with thousands of files, such as one with its `.git` folder, extracts normally. **Archive size limit** and **Archive entry limit** in **Settings > Tools > File explorer > APK files** can add a fixed ceiling; both are **No limit** by default.

## Latest build shortcut

When you have a project folder open in the editor's sidebar (**Files**), the panel checks `app/build/outputs/apk/` and `build/outputs/apk/` in the background and pins the newest `.apk` at the top under **Latest build** so you can inspect or install it in two taps.
