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

- **Overwrite file?** box, asked only when a name clashes ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599))
- **Apply to all files** reuses one answer for every clash ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599))
- **Hide** button on extract, copy, move and compress boxes ([`1e8e887`](https://github.com/theforgottenmanofwild/WhatCode/commit/1e8e887ae5328a357010f302790fd99171fa2eaa), [`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599), [`e340504`](https://github.com/theforgottenmanofwild/WhatCode/commit/e3405049db3d76da2bb6d71c2a072130892ddb37))
- **Keep the screen from turning off** choice in those boxes ([`1e8e887`](https://github.com/theforgottenmanofwild/WhatCode/commit/1e8e887ae5328a357010f302790fd99171fa2eaa))
- Progress boxes name the file being worked on ([`1e8e887`](https://github.com/theforgottenmanofwild/WhatCode/commit/1e8e887ae5328a357010f302790fd99171fa2eaa), [`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599), [`e340504`](https://github.com/theforgottenmanofwild/WhatCode/commit/e3405049db3d76da2bb6d71c2a072130892ddb37))
- **Move to Trash** action in the row menu, apart from **Delete** ([`6eef128`](https://github.com/theforgottenmanofwild/WhatCode/commit/6eef128cb6ecaa630c92ed5640587e5930efd181))
- **Terminal** screen in the menu, a real shell that runs in Termux ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2), [`40499ce`](https://github.com/theforgottenmanofwild/WhatCode/commit/40499cec5cfb9765bd401e19b55f11d473b3f0a1))
- nano, vim, htop, git and `[Y/n]` prompts work as in Termux ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2), [`40499ce`](https://github.com/theforgottenmanofwild/WhatCode/commit/40499cec5cfb9765bd401e19b55f11d473b3f0a1))
- Terminal quick panel under the editor, with a button and a shortcut ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2))
- Several terminal tabs that keep running when you switch screens ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2), [`40499ce`](https://github.com/theforgottenmanofwild/WhatCode/commit/40499cec5cfb9765bd401e19b55f11d473b3f0a1))
- Optional guided setup that can download Termux from GitHub ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2))
- Extra-keys row, text selection, paste and pinch to resize the text ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2))
- Colors, mouse and full-screen programs in the terminal ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2))
- **Settings > Terminal** for Termux status, the server, sessions, look and keys ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2))
- **Termux files** under **Storage** in the explorer's menu, a read-only look at the files inside Termux ([`550195c`](https://github.com/theforgottenmanofwild/WhatCode/commit/550195cb7ad81bc301647e1b4b7f70e55d7c8577), [`97ca857`](https://github.com/theforgottenmanofwild/WhatCode/commit/97ca8576a57fd6320b36005453474a7b2cb26072), [`fa0e0a6`](https://github.com/theforgottenmanofwild/WhatCode/commit/fa0e0a6d759f30c4db361ffbb7f2c5e039de24af))
- Tap a file in Termux to read it as text in a read-only tab ([`97ca857`](https://github.com/theforgottenmanofwild/WhatCode/commit/97ca8576a57fd6320b36005453474a7b2cb26072))
- Home, Programs, Temp and Root buttons, and a path you can tap ([`97ca857`](https://github.com/theforgottenmanofwild/WhatCode/commit/97ca8576a57fd6320b36005453474a7b2cb26072))
- Sort, show hidden files, **Properties**, **Copy path** and **Open terminal here** in Termux files ([`97ca857`](https://github.com/theforgottenmanofwild/WhatCode/commit/97ca8576a57fd6320b36005453474a7b2cb26072))
- **Update the server** button when the server in Termux is older than the app ([`97ca857`](https://github.com/theforgottenmanofwild/WhatCode/commit/97ca8576a57fd6320b36005453474a7b2cb26072))
- **Run** button beside the editor's menu ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))
- HTML and SVG files open in a new in-app web view, with their styles, scripts and images ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))
- Other files and projects run in the terminal with a suggested command, asked once per project ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))
- Long-press **Run** to change the command ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))
- **Open in web view** bar when a program in the terminal serves a page ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))
- Console with error count in the web view ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))
- **Run and terminal** in the sidebar, with the project's tools (install, build, test...) ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))
- **Run** key for the key rows ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))
- **Settings > Terminal > Run** to forget remembered commands ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))

## 🚀 Improved

- Moving to Trash is fast, even for big folders ([`33b0796`](https://github.com/theforgottenmanofwild/WhatCode/commit/33b0796b882f6357d48257e334e38f21278d055a), [`e340504`](https://github.com/theforgottenmanofwild/WhatCode/commit/e3405049db3d76da2bb6d71c2a072130892ddb37))
- Extracting archives with tens of thousands of files is much faster ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599), [`9e74545`](https://github.com/theforgottenmanofwild/WhatCode/commit/9e74545c308558805f92bc22e6ec76b98029b637))
- Compressing folders with many files to ZIP is faster ([`52430f0`](https://github.com/theforgottenmanofwild/WhatCode/commit/52430f0166362c9395a24e75b5c83e0e015df14f))
- Finished Extract and Compress messages show the time and files per second ([`f818380`](https://github.com/theforgottenmanofwild/WhatCode/commit/f8183807311191d5643ca9b673cd5c682614c589))

## ⚙️ Changed

- Trash is a hidden `.WhatCodeTrash` folder on each storage ([`33b0796`](https://github.com/theforgottenmanofwild/WhatCode/commit/33b0796b882f6357d48257e334e38f21278d055a), [`e340504`](https://github.com/theforgottenmanofwild/WhatCode/commit/e3405049db3d76da2bb6d71c2a072130892ddb37))
- **Archive size limit** and **Archive entry limit** now default to **No limit** ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599))
- Zip bombs are caught by unpack ratio and free space ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599))
- **Delete** now always removes items permanently ([`6eef128`](https://github.com/theforgottenmanofwild/WhatCode/commit/6eef128cb6ecaa630c92ed5640587e5930efd181))
- The menu strip now holds **File explorer**, **Code editor** and **Terminal** ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2))
- Asks for **Run commands in Termux environment** when the terminal is first used ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2))
- The terminal settings are part of **Import and export** ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2))
- The Tab key is labelled **TAB**, like SHFT, CTRL and ALT ([`a798ece`](https://github.com/theforgottenmanofwild/WhatCode/commit/a798ece0ffdd1948d3b319ecfdafe493dfb762f2))

## 🧩 Bug fixes

- Delete, Trash, copy and move boxes no longer say "1 B of 1 B" ([`1e8e887`](https://github.com/theforgottenmanofwild/WhatCode/commit/1e8e887ae5328a357010f302790fd99171fa2eaa), [`e340504`](https://github.com/theforgottenmanofwild/WhatCode/commit/e3405049db3d76da2bb6d71c2a072130892ddb37))
- Progress no longer jumps to done before an item is processed ([`e340504`](https://github.com/theforgottenmanofwild/WhatCode/commit/e3405049db3d76da2bb6d71c2a072130892ddb37))
- Compress no longer shows 100% from the start ([`1e8e887`](https://github.com/theforgottenmanofwild/WhatCode/commit/1e8e887ae5328a357010f302790fd99171fa2eaa), [`e340504`](https://github.com/theforgottenmanofwild/WhatCode/commit/e3405049db3d76da2bb6d71c2a072130892ddb37))
- **Cancel** now stops a slow move to Trash at once ([`33b0796`](https://github.com/theforgottenmanofwild/WhatCode/commit/33b0796b882f6357d48257e334e38f21278d055a), [`e340504`](https://github.com/theforgottenmanofwild/WhatCode/commit/e3405049db3d76da2bb6d71c2a072130892ddb37))
- Items no longer go missing from Trash if the app stops mid-delete ([`33b0796`](https://github.com/theforgottenmanofwild/WhatCode/commit/33b0796b882f6357d48257e334e38f21278d055a))
- Projects with a `.git` folder no longer fail as zip bombs ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599))
- An unsafe `..` entry is skipped instead of stopping extraction ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599))
- A cancelled or failed extract leaves no half-written file ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599))
- Cancelling a **Replace** no longer damages the original file ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599))
- The preview, large-file viewer and hex viewer no longer sit under the status bar ([`f0ee8d5`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0ee8d56a830a8ba1e070a82db32d47cc7cd2137))

## 🧹 Removed

- The **If a file already exists** choice in the Extract box ([`8bc8fe3`](https://github.com/theforgottenmanofwild/WhatCode/commit/8bc8fe34d8e16f1dd6cfb9706ff8861037bb5599))
- The **Move deleted items to Trash** setting, replaced by the two actions ([`6eef128`](https://github.com/theforgottenmanofwild/WhatCode/commit/6eef128cb6ecaa630c92ed5640587e5930efd181))

## 🔧 Under the hood

- Jobs count items or bytes in one shared `JobProgress` ([`1e8e887`](https://github.com/theforgottenmanofwild/WhatCode/commit/1e8e887ae5328a357010f302790fd99171fa2eaa))
- The terminal emulator is written in the app, with no library ([`185b7d4`](https://github.com/theforgottenmanofwild/WhatCode/commit/185b7d43215ea5a5fff44342c01143b06c7aade2))
- A small Go server, `wcterm`, runs in Termux and ships in the app ([`40499ce`](https://github.com/theforgottenmanofwild/WhatCode/commit/40499cec5cfb9765bd401e19b55f11d473b3f0a1))
- `wcterm` also serves a read-only file view over its own WebSocket, as server version 2 ([`550195c`](https://github.com/theforgottenmanofwild/WhatCode/commit/550195cb7ad81bc301647e1b4b7f70e55d7c8577))
