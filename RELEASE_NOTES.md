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

- **Built-in terminal (Alpine Linux)**: WhatCode now includes a built-in terminal powered by Alpine Linux and the bundled `wcterm` server—no external Termux app required
- **Built-in native Git (Eclipse JGit)**: Full Git integration (status, diff, hunk staging, commit, amend, branches, tags, stashes, remotes, reflog, blame, conflict resolution, clone, fetch, pull, and push) now runs natively inside the app without needing Termux or external `git` binaries
- A **Terminal backend** setting in **Settings > Tools > Terminal** to switch between **Built-in (Alpine Linux)** (default) and **Termux**
- A **Git** panel in the editor's sidebar: changes, stage, commit, amend, push, pull and fetch ([`2e39127`](https://github.com/theforgottenmanofwild/WhatCode/commit/2e39127f60d8aeec881745539f3360df99bdd593))
- Git screens for the history graph, branches, stashes, tags, remotes and the reflog ([`2e39127`](https://github.com/theforgottenmanofwild/WhatCode/commit/2e39127f60d8aeec881745539f3360df99bdd593))
- Diffs you can stage or discard by hunk, under each other or side by side ([`2e39127`](https://github.com/theforgottenmanofwild/WhatCode/commit/2e39127f60d8aeec881745539f3360df99bdd593))
- A conflict resolver that settles each block with ours, theirs or both ([`2e39127`](https://github.com/theforgottenmanofwild/WhatCode/commit/2e39127f60d8aeec881745539f3360df99bdd593))
- Change bars beside the line numbers, and **Compare with HEAD** in the **⋮** menu ([`2e39127`](https://github.com/theforgottenmanofwild/WhatCode/commit/2e39127f60d8aeec881745539f3360df99bdd593))
- Git choices are part of **Import and export** ([`2e39127`](https://github.com/theforgottenmanofwild/WhatCode/commit/2e39127f60d8aeec881745539f3360df99bdd593))
- The **Create archive** box: format, level, password, volumes, delete sources, one archive each ([`c68a9a0`](https://github.com/theforgottenmanofwild/WhatCode/commit/c68a9a023c82133cac0c8633d575d86c72c805b4), [`597d902`](https://github.com/theforgottenmanofwild/WhatCode/commit/597d9025074fce1ac1d44641c76423fe6ac0d465))
- **Compress to** `*.zip`, **Compress to** `*.7z` and **Compress…** in a row's menu ([`c68a9a0`](https://github.com/theforgottenmanofwild/WhatCode/commit/c68a9a023c82133cac0c8633d575d86c72c805b4))
- Making 7z, tar, tar.gz, tar.bz2, tar.xz, tar.lz4 and tar.zstd archives ([`261c773`](https://github.com/theforgottenmanofwild/WhatCode/commit/261c77323b6ae48693c07f02a6eda1dc37270bea))
- Zip passwords with ZipCrypto, AES-128 or AES-256, and 7z passwords ([`261c773`](https://github.com/theforgottenmanofwild/WhatCode/commit/261c77323b6ae48693c07f02a6eda1dc37270bea))
- Archives split into volumes of 10 MB up to 4 GB ([`261c773`](https://github.com/theforgottenmanofwild/WhatCode/commit/261c77323b6ae48693c07f02a6eda1dc37270bea))
- A **Password** box when a locked archive is browsed, opened or extracted ([`c68a9a0`](https://github.com/theforgottenmanofwild/WhatCode/commit/c68a9a023c82133cac0c8633d575d86c72c805b4))
- Browsing and extracting 7z, RAR 4, tar, cpio, ar, arj, single squeezed files and split archives ([`261c773`](https://github.com/theforgottenmanofwild/WhatCode/commit/261c77323b6ae48693c07f02a6eda1dc37270bea))
- **Language servers**: connect the editor to a language server on another computer from **Settings > Language servers**, with a switch and a `host:port` address for each language and a **Test connection** button ([`0bf7d9e`](https://github.com/theforgottenmanofwild/WhatCode/commit/0bf7d9e1263ac39c95a1183ff524946c3d2c968d), [`0488893`](https://github.com/theforgottenmanofwild/WhatCode/commit/04888930ec517ec2eaa543277f48ee68fee4ea5a))
- Errors and warnings from a server marked with wavy lines in the text, and **⋮ > Problems** to list them and jump to one ([`0bf7d9e`](https://github.com/theforgottenmanofwild/WhatCode/commit/0bf7d9e1263ac39c95a1183ff524946c3d2c968d))
- A server's suggestions in the completion list, ahead of the words from your files ([`0bf7d9e`](https://github.com/theforgottenmanofwild/WhatCode/commit/0bf7d9e1263ac39c95a1183ff524946c3d2c968d))
- **Go to definition**, **Show information**, **Format document** and **Rename symbol** in the **⋮** menu, for a language whose server is connected; rename also changes the other open files ([`0bf7d9e`](https://github.com/theforgottenmanofwild/WhatCode/commit/0bf7d9e1263ac39c95a1183ff524946c3d2c968d))
- The **Language servers** choices are part of **Import and export** ([`0bf7d9e`](https://github.com/theforgottenmanofwild/WhatCode/commit/0bf7d9e1263ac39c95a1183ff524946c3d2c968d))
- **Emmet abbreviations**: press **Tab** after `ul>li.item$*3`, `div#main>p{Hello}` or `(header>nav)+main` to write the markup, with nesting, siblings, climbing, groups, multiplying, numbering, ids, classes, attributes, text, lorem and short names such as `a:link` and `input:c` ([`bf06acd`](https://github.com/theforgottenmanofwild/WhatCode/commit/bf06acd49e7eb30c63c760bf0af798507e6324bc), [`57f8f25`](https://github.com/theforgottenmanofwild/WhatCode/commit/57f8f25216281f1cb2925bbc0932a95c2727d994))
- Emmet in XML, SVG, JSX and TSX files, and CSS shortcuts like `pos:a`, `jc:sb` and properties written in part, in CSS, SCSS and Less ([`30ce13e`](https://github.com/theforgottenmanofwild/WhatCode/commit/30ce13ed79491504926a3031193cae6b6ef1e3e3))
- A small hint above the cursor that shows what **Tab** would write ([`c0b066b`](https://github.com/theforgottenmanofwild/WhatCode/commit/c0b066b102c5a113347150b72872513aee6375c9))
- A **Snippets** setting for where the cursor goes after an abbreviation expands: the end, or the first empty attribute or element with **Tab** moving on ([`0434cf9`](https://github.com/theforgottenmanofwild/WhatCode/commit/0434cf9595253cbfed8916e1ee07bda2d260741a))
- The Emmet choices are part of **Import and export** ([`0434cf9`](https://github.com/theforgottenmanofwild/WhatCode/commit/0434cf9595253cbfed8916e1ee07bda2d260741a), [`57f8f25`](https://github.com/theforgottenmanofwild/WhatCode/commit/57f8f25216281f1cb2925bbc0932a95c2727d994))
- **Run JavaScript in the web view console**: a line at the bottom of the console runs what you type in the page, with `await` and promises, and shows the result or the error ([`3023129`](https://github.com/theforgottenmanofwild/WhatCode/commit/3023129c5287111f75679abb87d30a7b629c7709), [`d9424f8`](https://github.com/theforgottenmanofwild/WhatCode/commit/d9424f8acd44e1ff1bd8aa952685d2c0bf5bd879), [`b241932`](https://github.com/theforgottenmanofwild/WhatCode/commit/b241932503baf999b94fb6953166977b864e4286))
- Results that open when tapped: an object, array, map, set or error shows as one line and opens to its entries, with a **Copy result** button ([`3023129`](https://github.com/theforgottenmanofwild/WhatCode/commit/3023129c5287111f75679abb87d30a7b629c7709), [`d9424f8`](https://github.com/theforgottenmanofwild/WhatCode/commit/d9424f8acd44e1ff1bd8aa952685d2c0bf5bd879))
- A history of the lines you type, with **▲** and **▼** or a swipe on the field; **Remember web view console lines** in **Settings > Tools > Code editor > Tabs** keeps them for next time, and they are not part of a backup ([`d9424f8`](https://github.com/theforgottenmanofwild/WhatCode/commit/d9424f8acd44e1ff1bd8aa952685d2c0bf5bd879), [`b241932`](https://github.com/theforgottenmanofwild/WhatCode/commit/b241932503baf999b94fb6953166977b864e4286))
- **Full access to Termux files**: the **Termux files** screen is no longer view only; open a file in the editor, **Save** it back, and make, rename, copy, move and delete files and folders, with the file explorer's row menu and selecting many ([`cd7e122`](https://github.com/theforgottenmanofwild/WhatCode/commit/cd7e122d932e5641f935b5e44df485757f8a06cb), [`c0ecf36`](https://github.com/theforgottenmanofwild/WhatCode/commit/c0ecf365f7280065f9ce3823b0ebfea6faabc4d6), [`4f0acd4`](https://github.com/theforgottenmanofwild/WhatCode/commit/4f0acd4e1c5eab2087f72fc8c03ca38d078199cb), [`20d2692`](https://github.com/theforgottenmanofwild/WhatCode/commit/20d26929b145f15f189692505fc353bd0e3c2ff1))
- Saving a Termux file asks first when it was changed in Termux after you opened it, with **Replace**, **Discard mine** and **Save as…**, and never leaves a half-written file if the connection drops ([`77635d7`](https://github.com/theforgottenmanofwild/WhatCode/commit/77635d79793886c3fe9c00d8159b15bfb4431c43), [`7421a99`](https://github.com/theforgottenmanofwild/WhatCode/commit/7421a9971ad99c70cfef7d06d1e89499a930aab7), [`c0ecf36`](https://github.com/theforgottenmanofwild/WhatCode/commit/c0ecf365f7280065f9ce3823b0ebfea6faabc4d6))
- A **Trash** for Termux files, with **Undo** after a move or a move to the Trash, **Restore**, **Delete for good** and **Empty Trash** ([`cd7e122`](https://github.com/theforgottenmanofwild/WhatCode/commit/cd7e122d932e5641f935b5e44df485757f8a06cb), [`2e184da`](https://github.com/theforgottenmanofwild/WhatCode/commit/2e184dadd39234e78f66ece0f1edb8e83f465bdb))
- **New file** in Termux files offers the same templates as the file explorer ([`0468c67`](https://github.com/theforgottenmanofwild/WhatCode/commit/0468c6731d0e15922608c8669ff187301ec4a533))
- **Remote files**: a screen for the files on your FTP, FTPS and SFTP servers, opened from **Remote files** under **Storage** in the explorer's menu ([`cbad41e`](https://github.com/theforgottenmanofwild/WhatCode/commit/cbad41e9713a944690378e939eeba11f8ac9dcd6))
- Edit a remote file in a tab and save it back; a save checks that the file did not change on the server, and goes through a part file so a dropped connection leaves the old file as it was ([`cbad41e`](https://github.com/theforgottenmanofwild/WhatCode/commit/cbad41e9713a944690378e939eeba11f8ac9dcd6), [`899bd57`](https://github.com/theforgottenmanofwild/WhatCode/commit/899bd5763063966480cf5115a14c28494bf7663b))
- Make, rename, delete, upload and download files and folders on a server, with a progress box and Cancel ([`cbad41e`](https://github.com/theforgottenmanofwild/WhatCode/commit/cbad41e9713a944690378e939eeba11f8ac9dcd6))
- An **SSH shell** in the terminal screen for SFTP and SSH connections, with **Reconnect** ([`cbad41e`](https://github.com/theforgottenmanofwild/WhatCode/commit/cbad41e9713a944690378e939eeba11f8ac9dcd6))
- **Settings > Tools > Remote connections**: save, edit, test and delete connections, with the first-time trust question for a server's host key or certificate and a loud warning when it changes ([`a807f57`](https://github.com/theforgottenmanofwild/WhatCode/commit/a807f57d22685b738dab9a6a814cd733b764f343), [`484ce82`](https://github.com/theforgottenmanofwild/WhatCode/commit/484ce8262669b9100a9184ba76cf76ac0668a401))
- SSH keys made in the app (Ed25519 or RSA 4096) or imported from a file, and a warning when a plain FTP connection is saved ([`7665798`](https://github.com/theforgottenmanofwild/WhatCode/commit/7665798f0f82aca1b2db6633cce84cc59a80992f), [`8953cf1`](https://github.com/theforgottenmanofwild/WhatCode/commit/8953cf15085c2127692d8a828d39591f8fd95a88))
- Passwords and private keys are locked with the Android Keystore and are never part of **Import and export** ([`7665798`](https://github.com/theforgottenmanofwild/WhatCode/commit/7665798f0f82aca1b2db6633cce84cc59a80992f), [`a807f57`](https://github.com/theforgottenmanofwild/WhatCode/commit/a807f57d22685b738dab9a6a814cd733b764f343))
- Plain words for what failed: address not found, refused, no answer, wrong login, host key or certificate problems ([`a22ac39`](https://github.com/theforgottenmanofwild/WhatCode/commit/a22ac396cb22060f5609ad0340853e3b2ec653bc))
- **Open in code editor** in the row menu of a folder, in the file explorer, Termux files and Remote files ([`18c3c95`](https://github.com/theforgottenmanofwild/WhatCode/commit/18c3c9564e39a567faed002781e94fabf1c0290d))
- An **Open folder** button in Remote files for the folder you are in ([`18c3c95`](https://github.com/theforgottenmanofwild/WhatCode/commit/18c3c9564e39a567faed002781e94fabf1c0290d))
- A folder of Termux or on a server can be the editor's folder, shown in the sidebar's **Files** tree ([`18c3c95`](https://github.com/theforgottenmanofwild/WhatCode/commit/18c3c9564e39a567faed002781e94fabf1c0290d))
- That folder is remembered for the next start ([`18c3c95`](https://github.com/theforgottenmanofwild/WhatCode/commit/18c3c9564e39a567faed002781e94fabf1c0290d))
- A file tapped in that tree opens as a tab and saves back to its place ([`18c3c95`](https://github.com/theforgottenmanofwild/WhatCode/commit/18c3c9564e39a567faed002781e94fabf1c0290d))
- The file that is open is highlighted in the tree ([`18c3c95`](https://github.com/theforgottenmanofwild/WhatCode/commit/18c3c9564e39a567faed002781e94fabf1c0290d))
- Termux and server files that were open come back in their tabs when the app starts ([`4e932f4`](https://github.com/theforgottenmanofwild/WhatCode/commit/4e932f41f3248956f0caf67eda3187f54baf5875))
- They are read one after the other, so the app does not wait on the network ([`4e932f4`](https://github.com/theforgottenmanofwild/WhatCode/commit/4e932f41f3248956f0caf67eda3187f54baf5875))
- A file that cannot be reopened is left out, and a message names it ([`4e932f4`](https://github.com/theforgottenmanofwild/WhatCode/commit/4e932f41f3248956f0caf67eda3187f54baf5875))
- **Semantic colors** from language servers: classes, functions, properties and constants are colored by what they are, over the built-in colors, without changing your text ([`330236c`](https://github.com/theforgottenmanofwild/WhatCode/commit/330236cce2d766f722c65f6e152da8ad48a87510))
- **Semantic colors** and **Biggest file** under **Settings > Language servers > Editing**, and a **Semantic colors** switch on each server's page; they are part of **Import and export** ([`330236c`](https://github.com/theforgottenmanofwild/WhatCode/commit/330236cce2d766f722c65f6e152da8ad48a87510))
- **Inlay hints** from language servers: the types and parameter names a server knows are written faintly at the end of the line, such as `count: number` or `host: "host"`, without changing your text or moving your cursor ([`ebf4757`](https://github.com/theforgottenmanofwild/WhatCode/commit/ebf47579dd57740712892f5e375a6942388d6b00))
- Tap a hint to read it in full, go to where it leads, write it into your code or copy it; a line with more hints than fit shows a `+3` chip that lists them ([`ebf4757`](https://github.com/theforgottenmanofwild/WhatCode/commit/ebf47579dd57740712892f5e375a6942388d6b00))
- The TypeScript, Go, Lua and Luau servers are told to send hints, with parameter names for literal arguments only so a phone screen stays readable ([`ebf4757`](https://github.com/theforgottenmanofwild/WhatCode/commit/ebf47579dd57740712892f5e375a6942388d6b00))
- **Inlay hints**, **Which hints**, **Hide hints and lenses on the line you type on** and **Biggest file for hints** under **Settings > Language servers > Editing**, an **Inlay hints** switch on each server's page (on by default), and **Hide inlay hints** in the **⋮** menu; they are part of **Import and export** ([`ebf4757`](https://github.com/theforgottenmanofwild/WhatCode/commit/ebf47579dd57740712892f5e375a6942388d6b00))
- **Code lens** from language servers: small underlined words such as `3 references`, `2 implementations` or `Run test` are written at the end of the line they belong to, after the inlay hints, without changing your text or moving your cursor ([`43a171d`](https://github.com/theforgottenmanofwild/WhatCode/commit/43a171d3844cb839963051799053e56f3bc15ea6))
- Tap a lens that lists places to open the list (or go there when there is one); tap one that runs something to have the server run it; a line with more lenses than fit shows a `+2` chip that lists them ([`43a171d`](https://github.com/theforgottenmanofwild/WhatCode/commit/43a171d3844cb839963051799053e56f3bc15ea6))
- Lenses move with your typing, the line you type on shows none, and the words a server fills in only on request are asked for the lenses on and around the screen a few at a time ([`43a171d`](https://github.com/theforgottenmanofwild/WhatCode/commit/43a171d3844cb839963051799053e56f3bc15ea6))
- The TypeScript servers are told to send references and implementations, on classes, interfaces, methods and properties but not on every function ([`43a171d`](https://github.com/theforgottenmanofwild/WhatCode/commit/43a171d3844cb839963051799053e56f3bc15ea6))
- **Code lens**, **Which lenses** and **Biggest file for code lens** under **Settings > Language servers > Editing**, a **Code lens** switch on each server's page (on by default), and **Hide code lens** in **More language server actions…** in the **⋮** menu; they are part of **Import and export** ([`43a171d`](https://github.com/theforgottenmanofwild/WhatCode/commit/43a171d3844cb839963051799053e56f3bc15ea6))
- **Symbols in the project…** in the **⋮** menu: type part of a name and the language servers find that class, function or constant in any file of the project, listed with what it is, where it is and its file and line; tap one to open it with the cursor on its name ([`e41da9b`](https://github.com/theforgottenmanofwild/WhatCode/commit/e41da9bcb8d7a654953851ffc1d637f4d87ef55a))
- Every running server of the project is asked and the answers are joined and put in order, the best fit first; words before the last one, such as `User.save`, say where the name is ([`e41da9b`](https://github.com/theforgottenmanofwild/WhatCode/commit/e41da9bcb8d7a654953851ffc1d637f4d87ef55a))
- **Symbols in the project** and **Most symbols listed** under **Settings > Language servers > Editing**, and the **Definitions, references and symbols** switch on each server's page also covers it; they are part of **Import and export** ([`e41da9b`](https://github.com/theforgottenmanofwild/WhatCode/commit/e41da9bcb8d7a654953851ffc1d637f4d87ef55a))

## 🚀 Improved

- Update checks still work when GitHub's request limit is used up, by reading the public release feed instead (release notes are blank on that path) ([`20f8a21`](https://github.com/theforgottenmanofwild/WhatCode/commit/20f8a2107dce439eb191ce661ecc3868418f1902))

## ⚙️ Changed

- **Compress to ZIP** in a row's menu is now three entries, and opens the **Create archive** box ([`c68a9a0`](https://github.com/theforgottenmanofwild/WhatCode/commit/c68a9a023c82133cac0c8633d575d86c72c805b4))

## 🧩 Bug fixes

- The update error says when GitHub's request limit resets, instead of a cut-off "(t..." ([`20f8a21`](https://github.com/theforgottenmanofwild/WhatCode/commit/20f8a2107dce439eb191ce661ecc3868418f1902))
- Setting up the built-in terminal no longer fails with "EISDIR (Is a directory)" when it starts from two places at once, and a damaged download is reported clearly ([`43397b6`](https://github.com/theforgottenmanofwild/WhatCode/commit/43397b66e03295556b1ff8db0a3a8fed75e42fcc))
- The Git panel works with a folder opened from Termux, and no longer asks to open a folder that is already open ([`43397b6`](https://github.com/theforgottenmanofwild/WhatCode/commit/43397b66e03295556b1ff8db0a3a8fed75e42fcc))
- Git no longer waits for the terminal to connect in folders the app can open itself ([`43397b6`](https://github.com/theforgottenmanofwild/WhatCode/commit/43397b66e03295556b1ff8db0a3a8fed75e42fcc))
- The code editor no longer leaves an empty strip at its side when the file has nothing to fold ([`43397b6`](https://github.com/theforgottenmanofwild/WhatCode/commit/43397b66e03295556b1ff8db0a3a8fed75e42fcc))

## 🧹 Removed



## 🔧 Under the hood

- Bundled `wcterm` binaries in `jniLibs` (`libwcterm.so`) for direct in-app execution on Android 10+ (`targetSdk = 35`)
- Added `BuiltinEnv` and `TarExtractor` for on-demand Alpine minirootfs provisioning, plus Eclipse JGit (`NativeGitBackend`) for in-process Git operations
- The terminal server is version 3 and serves git as well as the shells and the file view ([`2e39127`](https://github.com/theforgottenmanofwild/WhatCode/commit/2e39127f60d8aeec881745539f3360df99bdd593))
- The terminal server is version 6 and can save, create, move, copy, delete, change permissions and keep a Trash ([`1487e7a`](https://github.com/theforgottenmanofwild/WhatCode/commit/1487e7a06adac5caaf1f51f8ca72aa3ecd7af08d), [`bccf352`](https://github.com/theforgottenmanofwild/WhatCode/commit/bccf3520efe6b3a37258144af5ad1ed28d9b155a), [`08da15e`](https://github.com/theforgottenmanofwild/WhatCode/commit/08da15ed7a5305f795a939519d60bad0dc6b8c91))
- Archive support uses Commons Compress, XZ for Java, zip4j, zstd-jni and junrar, with tests for every format and level ([`261c773`](https://github.com/theforgottenmanofwild/WhatCode/commit/261c77323b6ae48693c07f02a6eda1dc37270bea))
