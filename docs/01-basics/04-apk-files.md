# APK files

Inspect `.apk` files, compare them with what is already installed, and install or share them from the file explorer.

## Tapping an APK

Tapping a `.apk` file in the file explorer opens a sheet with **APK info**, **Install**, **Browse contents**, **Extract** and **Share** (or goes straight to info, install or browsing archive contents, depending on **Settings > Tools > File explorer > Archives and APKs**).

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

- If WhatCode is not yet allowed to install unknown apps, a prompt explains why in one line and opens Android's permission screen.
- When installing fails, the message names the cause (signature mismatch, downgrade, low storage, damaged package, blocked or cancelled).
- After a successful install, the explorer can ask whether to delete the `.apk` file, delete it automatically, or always keep it (see [File explorer settings](../05-the-app/05-file-explorer-settings.md#archives-and-apks)).

## Browsing and extracting archives

**Browse contents** opens archives read-only right in the file explorer. It reads `.apk`, `.zip`, `.jar` and `.aar` (also a zip in pieces, `.z01`), `.7z`, `.tar` alone or squeezed as `.tar.gz`, `.tgz`, `.tar.bz2`, `.tar.xz`, `.tar.lzma`, `.tar.zst` or `.tar.lz4`, a single squeezed file (`.gz`, `.bz2`, `.xz`, `.lzma`, `.zst`, `.lz4`), `.cpio`, `.ar` and `.arj`, and a 7z or tar split into numbered pieces (`.001`, `.002`…) from the first piece. Links inside a tar are left out, because one could point out of the folder it is extracted to.

**RAR is experimental.** `.rar` files (RAR 4 and 5) can be browsed and extracted, and the app says so when you do; check the extracted files. Password-protected RAR archives (locked contents or locked names) ask for their password. To read one, WhatCode keeps a temporary copy of it without encryption, still compressed, in its private storage and deletes it when you leave the archive. RAR archives split into parts (`.part1.rar`, `.part2.rar`, or the older `.rar`, `.r00`) open from their `.rar` file when all the parts are in the same folder; they are first joined into a temporary copy in private storage, which takes as much space as the archive (opening it can briefly need up to three times that). `.rar` files can't be created.

- A **Password** box asks when something is locked: a zip with ZipCrypto or AES, or a 7z. If the names themselves are locked, it asks before the list shows; otherwise it asks when you open or extract a locked file. **Wrong password** means the last one did not fit. Known limitation: a few RAR 4 files, such as some very small compressed ones, cannot be unpacked even with the right password, so for a RAR the box says the password is wrong or a file cannot be read. **Show** lets you see what you type. The password is kept only in memory, for the last few archives you used, and never written to the phone or to a settings backup; extracting goes on from the file that needed it, and the files before it stay where they are.

- Text entries open read-only in the editor with syntax highlighting.
- Compiled binary XML files (such as `AndroidManifest.xml`) are decoded automatically into readable XML using `resources.arsc` strings when present, and opened read-only in the editor.
- Binary entries (such as `classes.dex`, `.so` libraries and `resources.arsc`) open in the read-only **Hex viewer**, which also works directly on any binary file from the row menu (**Hex viewer**) or when a binary file is rejected by the [large-file viewer](../05-the-app/06-large-files.md#the-large-file-viewer).
- **Extract** unpacks the whole archive or any entry or folder inside it. While it works, a box shows the name of the file it is at and a progress bar with the amount unpacked. **Cancel** stops it and leaves no half-written file behind; **Hide** closes the box and lets it go on, and **Keep the screen from turning off** keeps the phone awake until it is done.
- When a file is already in the folder, an **Overwrite file?** box shows the existing file and the one in the archive, each with its size and date. Choose **Replace**, **Rename** (keeps both), **Skip** or **Cancel**. Tick **Apply to all files** to use the same answer for every other file that is already there. Nothing is asked if no name clashes.
- A path that would lead outside the folder (a `..` entry) is left out, never written, and the rest of the archive still extracts. The result message says how many were left out.
- A zip bomb is caught by how much an archive unpacks compared with its size, and you can still choose **Extract anyway**. Extraction does not start if the disk does not have room for it. A project with thousands of files, such as one with its `.git` folder, extracts normally. **Archive size limit** and **Archive entry limit** in **Settings > Tools > File explorer > Archives and APKs** can add a fixed ceiling; both are **No limit** by default.

## Making archives

**Compress to \*.zip**, **Compress to \*.7z** and **Compress…** in a row's menu (or in the **Actions** of a selection) open the **Create archive** box for what you picked. The first two start with that format; **Compress…** starts with the one you used last.

- **Archive** is the name; changing the format changes its ending. The **…** button next to it chooses another folder to save in, as a path. A name that is taken gets a number, as in `Books (2).zip`.
- **Archive format**: **7z**, **zip**, **tar**, **tar.bz2**, **tar.gz**, **tar.xz**, **tar.lz4** or **tar.zstd** (saved as `.tar.zst`).
- **Compression level**: **No compression**, **Fastest**, **Fast**, **Normal**, **Maximum** or **Ultra**. A plain **tar** is not squeezed, so it has no level. **Ultra** on 7z and tar.xz uses the strongest setting the phone has memory for, which can be a step lower than a computer's.
- **Encryption** (zip only): **Data (ZipCrypto)**, **Data (AES-128)** or **Data (AES-256)**, used when a **Password** is typed. A 7z with a password is always AES-256, and the tar formats have no password. AES-192 is not offered, because the zip library cannot write it.
- **Split into volumes**: **No**, **10 MB**, **100 MB**, **650 MB (CD)**, **700 MB (CD)**, **1 GB**, **4 GB (FAT32)** or **Custom…** (a size in MB). A zip is split into `.z01`, `.z02`… ending with the `.zip`; the other formats into `.001`, `.002`….
- **Split…** in the menu of an archive that already exists cuts it into `.001`, `.002`… pieces of the size you pick, with a box for deleting the original afterwards (off unless you tick it). Open or extract it from the `.001` piece; a split zip, RAR or single file is first joined into a temporary copy, which needs as much free space as the archive.
- **Join pieces** in the menu of a `.001` file puts the pieces back into one file without extracting it. It never writes over a file, and deletes the pieces only if you tick the box.
- While such a temporary copy (also for a split or locked RAR) is being made, a box shows how far it is and has **Cancel**. WhatCode checks the free space first, and keeps the copy while you browse that archive, so it is made only once; it is deleted when you leave the archive.
- **Delete source files after compression** removes what you packed, permanently and not to **Trash**, and only once every archive is whole.
- **Create separate archive** (when you picked more than one thing) makes one archive for each, named after it, instead of one holding all of them.

The box remembers the format, level, encryption and volume size for next time, never the password. While it works, a box shows the name of the file it is at and a progress bar, with **Cancel** and **Hide**. Cancel, or an error, leaves nothing behind: no half archive and no stray piece. Symbolic links inside a folder are left out, and the archive is never packed into itself. Each file in a 7z is packed on its own, so 7z's solid mode is not available.

## Latest build shortcut

When you have a project folder open in the editor's sidebar (**Files**), the panel checks `app/build/outputs/apk/` and `build/outputs/apk/` in the background and pins the newest `.apk` at the top under **Latest build** so you can inspect or install it in two taps. Tapping it opens the same sheet as an APK in the file explorer: **Browse contents** and **Extract** close the sidebar and continue in the explorer.
